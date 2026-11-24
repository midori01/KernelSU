// SPDX-License-Identifier: GPL-2.0-only
// SPDX-FileCopyrightText: 2026, 2027 \x
/*
 * This file is a downstream extension and NOT affiliated, endorsed by,
 * or maintained by the official KernelSU developers.
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License version 2 as
 * published by the Free Software Foundation.
 */

// selinux_hide's list, O(1) RCU-protected open-addressed hash tables

#ifndef __KSU_H_SELINUX_HIDE
#define __KSU_H_SELINUX_HIDE

void ksu_selinux_hide_init();
void ksu_selinux_hide_exit();

static int sepol_expected_argc(u32 cmd);

#define KSU_HIDE_MAX_ENTRIES   16384u
#define KSU_HIDE_MAX_STRTAB    (1u << 20)
#define KSU_HIDE_MAX_UR_LEN    128u
#define KSU_HIDE_MAX_TYPE_LEN  256u
#define KSU_HIDE_INLINE_LEN    16u

struct ksu_hide_type_slot {
	u64 inline_lo; // bytes [0..7], zero-padded
	u64 inline_hi; // bytes [8..15], zero-padded
	u32 hash;      // 0 == empty
	u32 off;       // byte offset in strtab (used when len > 16)
	u16 len;
	u16 _pad;
};

struct ksu_hide_type_db {
	struct rcu_head rcu;
	u32 mask; // capacity - 1 (power of 2, always > 2 * count)
	u32 count;
	u32 str_used;
	u32 str_off;
	struct ksu_hide_type_slot slots[];
};

struct ksu_hide_rule_slot {
	u32 h_pair; // 0 == empty
	u32 h1;
	u32 off1;
	u32 off2;
	u16 len1;
	u16 len2;
};

struct ksu_hide_rule_db {
	struct rcu_head rcu;
	u32 mask; // capacity - 1 (power of 2, always > 2 * count)
	u32 count;
	u32 str_used;
	u32 str_off;
	struct ksu_hide_rule_slot slots[];
};

struct ksu_hide_rr_slot {
	u32 seq;
} ____cacheline_aligned_in_smp;

static struct ksu_hide_type_db __rcu *ksu_hide_types __read_mostly = NULL;
static struct ksu_hide_rule_db __rcu *ksu_hide_rules __read_mostly = NULL;
static struct ksu_hide_rr_slot ksu_hide_rr[16];

static DEFINE_MUTEX(selinux_hide_list_mutex);

static void ksu_hide_type_db_free_rcu(struct rcu_head *head)
{
	kfree(container_of(head, struct ksu_hide_type_db, rcu));
}

static void ksu_hide_rule_db_free_rcu(struct rcu_head *head)
{
	kfree(container_of(head, struct ksu_hide_rule_db, rcu));
}

static __always_inline bool ksu_hide_isspace(char c)
{
	return c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\v' || c == '\f';
}

static __always_inline u32 ksu_hide_hash_pack(const char *s, size_t len, u64 *lo_out, u64 *hi_out)
{
	u32 h = 2166136261u;
	u64 lo = 0, hi = 0;
	for (size_t i = 0; i < len; i++) {
		u8 c = (u8)s[i];
		h ^= c;
		h *= 16777619u;
		if (i < 8)
			lo |= (u64)c << (i * 8);
		else if (i < KSU_HIDE_INLINE_LEN)
			hi |= (u64)c << ((i - 8) * 8);
	}
	*lo_out = lo;
	*hi_out = hi;
	return h ? h : 1u;
}

static __always_inline u32 ksu_hide_mix_pair(u32 h1, u32 h2)
{
	u32 h = (h1 * 2654435761u) ^ (h2 * 2246822519u);
	h ^= h >> 16;
	return h ? h : 1u;
}

static __always_inline bool ksu_hide_type_lookup(const struct ksu_hide_type_db *db,
						 const char *s, size_t len, u32 h, u64 lo, u64 hi)
{
	if (unlikely(!db || !db->count))
		return false;

	u32 mask = db->mask;
	u32 idx = h & mask;
	for (;;) {
		const struct ksu_hide_type_slot *sl = &db->slots[idx];
		u32 sh = sl->hash;
		u64 diff = (u64)(sh ^ h) | (u64)((size_t)sl->len ^ len) |
			   (sl->inline_lo ^ lo) | (sl->inline_hi ^ hi);
		if (!diff) {
			if (len <= KSU_HIDE_INLINE_LEN)
				return true;
			const char *strtab = (const char *)db + db->str_off;
			if (!memcmp(strtab + sl->off + KSU_HIDE_INLINE_LEN, s + KSU_HIDE_INLINE_LEN,
				    len - KSU_HIDE_INLINE_LEN))
				return true;
		}
		if (!sh)
			return false;
		idx = (idx + 1) & mask;
	}
}

static __always_inline bool ksu_hide_rule_lookup(const struct ksu_hide_rule_db *db,
						 const char *s1, size_t len1, u32 h1,
						 const char *s2, size_t len2, u32 h2)
{
	if (unlikely(!db || !db->count))
		return false;

	const char *strtab = (const char *)db + db->str_off;
	u32 hp = ksu_hide_mix_pair(h1, h2);
	u32 mask = db->mask;
	u32 idx = hp & mask;
	for (;;) {
		const struct ksu_hide_rule_slot *sl = &db->slots[idx];
		if (!sl->h_pair)
			return false;
		if (sl->h_pair == hp && sl->h1 == h1 &&
		    sl->len1 == len1 && sl->len2 == len2 &&
		    !memcmp(strtab + sl->off1, s1, len1) &&
		    !memcmp(strtab + sl->off2, s2, len2))
			return true;
		idx = (idx + 1) & mask;
	}
}

static noinline void ksu_add_shit_to_list(u32 cmd, const char *args[])
{
	if (!args || !args[0])
		return;

	mutex_lock_guard(&selinux_hide_list_mutex);

	int argc = sepol_expected_argc(cmd);

	if (cmd == KSU_SEPOLICY_CMD_TYPE || cmd == KSU_SEPOLICY_CMD_TYPE_ATTR ||
	    cmd == KSU_SEPOLICY_CMD_TYPE_STATE || cmd == KSU_SEPOLICY_CMD_ATTR) {
		const char *name = args[0];
		size_t nlen = strlen(name);
		if (!nlen || nlen > KSU_HIDE_MAX_TYPE_LEN)
			return;

		u64 lo = 0, hi = 0;
		u32 h = ksu_hide_hash_pack(name, nlen, &lo, &hi);
		struct ksu_hide_type_db *old_db = rcu_dereference_protected(
			ksu_hide_types, lockdep_is_held(&selinux_hide_list_mutex));
		if (ksu_hide_type_lookup(old_db, name, nlen, h, lo, hi))
			return;

		u32 old_count = old_db ? old_db->count : 0;
		u32 old_used = old_db ? old_db->str_used : 0;
		if (old_count >= KSU_HIDE_MAX_ENTRIES || nlen + 1 > KSU_HIDE_MAX_STRTAB - old_used) {
			pr_err_ratelimited("selinux_hide: type table full\n");
			return;
		}

		u32 new_count = old_count + 1;
		u32 new_cap = 32;
		while (new_cap <= new_count * 2)
			new_cap <<= 1;

		size_t new_str_off = offsetof(struct ksu_hide_type_db, slots) +
				     (size_t)new_cap * sizeof(struct ksu_hide_type_slot);
		u32 new_used = old_used + (u32)nlen + 1;

		struct ksu_hide_type_db *new_db = kzalloc(new_str_off + new_used, GFP_KERNEL);
		if (!new_db) {
			pr_err_ratelimited("selinux_hide: OOM tracking type\n");
			return;
		}

		new_db->mask = new_cap - 1;
		new_db->count = new_count;
		new_db->str_used = new_used;
		new_db->str_off = (u32)new_str_off;

		char *new_str = (char *)new_db + new_str_off;
		if (old_db) {
			memcpy(new_str, (const char *)old_db + old_db->str_off, old_used);
			u32 old_cap = old_db->mask + 1;
			for (u32 i = 0; i < old_cap; i++) {
				if (!old_db->slots[i].hash)
					continue;
				u32 idx = old_db->slots[i].hash & new_db->mask;
				while (new_db->slots[idx].hash)
					idx = (idx + 1) & new_db->mask;
				new_db->slots[idx] = old_db->slots[i];
			}
		}

		memcpy(new_str + old_used, name, nlen + 1);
		u32 idx = h & new_db->mask;
		while (new_db->slots[idx].hash)
			idx = (idx + 1) & new_db->mask;
		new_db->slots[idx].inline_lo = lo;
		new_db->slots[idx].inline_hi = hi;
		new_db->slots[idx].hash = h;
		new_db->slots[idx].off = old_used;
		new_db->slots[idx].len = (u16)nlen;

		rcu_assign_pointer(ksu_hide_types, new_db);
		if (old_db)
			call_rcu(&old_db->rcu, ksu_hide_type_db_free_rcu);

		pr_info("selinux_hide: tracking type: :%s:\n", name);

	} else if (argc >= 2) {
		if (!args[1])
			return;

		const char *src = args[0];
		const char *tgt = args[1];
		size_t slen = strlen(src);
		size_t tlen = strlen(tgt);
		if (!slen || !tlen || slen > KSU_HIDE_MAX_TYPE_LEN || tlen > KSU_HIDE_MAX_TYPE_LEN)
			return;

		u64 dummy_lo, dummy_hi;
		u32 h1 = ksu_hide_hash_pack(src, slen, &dummy_lo, &dummy_hi);
		u32 h2 = ksu_hide_hash_pack(tgt, tlen, &dummy_lo, &dummy_hi);
		struct ksu_hide_rule_db *old_db = rcu_dereference_protected(
			ksu_hide_rules, lockdep_is_held(&selinux_hide_list_mutex));
		if (ksu_hide_rule_lookup(old_db, src, slen, h1, tgt, tlen, h2))
			return;

		u32 old_count = old_db ? old_db->count : 0;
		u32 old_used = old_db ? old_db->str_used : 0;
		size_t needed = slen + 1 + tlen + 1;
		if (old_count >= KSU_HIDE_MAX_ENTRIES || needed > KSU_HIDE_MAX_STRTAB - old_used) {
			pr_err_ratelimited("selinux_hide: rule table full\n");
			return;
		}

		u32 new_count = old_count + 1;
		u32 new_cap = 64;
		while (new_cap <= new_count * 2)
			new_cap <<= 1;

		size_t new_str_off = offsetof(struct ksu_hide_rule_db, slots) +
				     (size_t)new_cap * sizeof(struct ksu_hide_rule_slot);
		u32 new_used = old_used + (u32)needed;

		struct ksu_hide_rule_db *new_db = kzalloc(new_str_off + new_used, GFP_KERNEL);
		if (!new_db) {
			pr_err_ratelimited("selinux_hide: OOM tracking rule\n");
			return;
		}

		new_db->mask = new_cap - 1;
		new_db->count = new_count;
		new_db->str_used = new_used;
		new_db->str_off = (u32)new_str_off;

		char *new_str = (char *)new_db + new_str_off;
		if (old_db) {
			memcpy(new_str, (const char *)old_db + old_db->str_off, old_used);
			u32 old_cap = old_db->mask + 1;
			for (u32 i = 0; i < old_cap; i++) {
				if (!old_db->slots[i].h_pair)
					continue;
				u32 idx = old_db->slots[i].h_pair & new_db->mask;
				while (new_db->slots[idx].h_pair)
					idx = (idx + 1) & new_db->mask;
				new_db->slots[idx] = old_db->slots[i];
			}
		}

		u32 off1 = old_used;
		u32 off2 = old_used + (u32)slen + 1;
		memcpy(new_str + off1, src, slen + 1);
		memcpy(new_str + off2, tgt, tlen + 1);

		u32 hp = ksu_hide_mix_pair(h1, h2);
		u32 idx = hp & new_db->mask;
		while (new_db->slots[idx].h_pair)
			idx = (idx + 1) & new_db->mask;
		new_db->slots[idx].h_pair = hp;
		new_db->slots[idx].h1 = h1;
		new_db->slots[idx].off1 = off1;
		new_db->slots[idx].off2 = off2;
		new_db->slots[idx].len1 = (u16)slen;
		new_db->slots[idx].len2 = (u16)tlen;

		rcu_assign_pointer(ksu_hide_rules, new_db);
		if (old_db)
			call_rcu(&old_db->rcu, ksu_hide_rule_db_free_rcu);

		pr_info("selinux_hide: tracking rule: :%s: :%s:\n", src, tgt);
	}
}

static __always_inline const char *ksu_extract_type_token(const char *p, const char *end,
							  const char **type_out, size_t *len_out)
{
	*type_out = NULL;
	*len_out = 0;

	// 1st field: user (bounded; stops at ':', NUL, or whitespace)
	const char *lim = ((size_t)(end - p) > KSU_HIDE_MAX_UR_LEN) ? p + KSU_HIDE_MAX_UR_LEN : end;
	while (p < lim && (u8)*p > ' ' && *p != ':')
		p++;
	while (p < lim && *p && *p != ':' && !ksu_hide_isspace(*p))
		p++;
	if (p >= end || *p != ':')
		return p;
	p++;

	// 2nd field: role (bounded)
	lim = ((size_t)(end - p) > KSU_HIDE_MAX_UR_LEN) ? p + KSU_HIDE_MAX_UR_LEN : end;
	while (p < lim && (u8)*p > ' ' && *p != ':')
		p++;
	while (p < lim && *p && *p != ':' && !ksu_hide_isspace(*p))
		p++;
	if (p >= end || *p != ':')
		return p;
	p++;

	// 3rd field: type (bounded; stops right at 3rd ':', NUL, or whitespace — never scans MLS)
	const char *t_start = p;
	lim = ((size_t)(end - p) > KSU_HIDE_MAX_TYPE_LEN) ? p + KSU_HIDE_MAX_TYPE_LEN : end;
	while (p < lim && (u8)*p > ' ' && *p != ':')
		p++;
	while (p < lim && *p && *p != ':' && !ksu_hide_isspace(*p))
		p++;
	if (p < end && *p && *p != ':' && !ksu_hide_isspace(*p))
		return p;

	size_t t_len = (size_t)(p - t_start);
	if (t_len) {
		*type_out = t_start;
		*len_out = t_len;
	}
	return p;
}

// Core lookup; when mutate == true, performs branchless in-place tail invalidation on writable buffers.
static __always_inline char *ksu_find_hidden_type_core(char *str, size_t limit_in,
						       const bool types_only, const bool mutate)
{
	if (unlikely(!str || !limit_in))
		return NULL;

	const char *p = str;
	const char *end = str + limit_in;
	const char *t1 = NULL, *t2 = NULL;
	size_t t1_len = 0, t2_len = 0;

	while (p < end && ksu_hide_isspace(*p))
		p++;
	p = ksu_extract_type_token(p, end, &t1, &t1_len);

	if (!types_only) {
		// Advance past remainder of token 1 to the whitespace before token 2
		for (;;) {
			while (p < end && (u8)*p > ' ')
				p++;
			if (p >= end || !*p || ksu_hide_isspace(*p))
				break;
			p++;
		}
		while (p < end && ksu_hide_isspace(*p))
			p++;
		if (p < end && *p)
			ksu_extract_type_token(p, end, &t2, &t2_len);
	}

	if (!t1 && !t2)
		return NULL;

	u64 lo1 = 0, hi1 = 0, lo2 = 0, hi2 = 0;
	u32 h1 = t1 ? ksu_hide_hash_pack(t1, t1_len, &lo1, &hi1) : 0;
	u32 h2 = (!types_only && t2) ? ksu_hide_hash_pack(t2, t2_len, &lo2, &hi2) : 0;
	char *hit = NULL;
	size_t hit_len = 0;

	rcu_read_lock();
	const struct ksu_hide_type_db *types = rcu_dereference(ksu_hide_types);
	bool hit1 = t1 && ksu_hide_type_lookup(types, t1, t1_len, h1, lo1, hi1);
	if (types_only) {
		hit = hit1 ? (char *)t1 : NULL;
		hit_len = hit1 ? t1_len : 0;
	} else {
		bool hit2 = t2 && ksu_hide_type_lookup(types, t2, t2_len, h2, lo2, hi2);
		bool hit_rule = false;
		if (t1 && t2) {
			const struct ksu_hide_rule_db *rules = rcu_dereference(ksu_hide_rules);
			hit_rule = ksu_hide_rule_lookup(rules, t1, t1_len, h1, t2, t2_len, h2);
		}
		if (hit1) {
			hit = (char *)t1;
			hit_len = t1_len;
		} else if (hit2 || hit_rule) {
			hit = (char *)t2;
			hit_len = t2_len;
		}
	}
	rcu_read_unlock();

	if (mutate) {
		static const char tbl[] = "@!\"#$%&'()*+,=>?apbqcresdtfvgwhx";
		char *slot_ptr = hit ? hit : (char *)(t1 ? t1 : t2);
		size_t slot_len = hit ? hit_len : (t1 ? t1_len : t2_len);
		u32 is_hit = (u32)(hit != NULL);
		u32 cpu_slot = task_cpu(current) & 15u;
		u32 seq = READ_ONCE(ksu_hide_rr[cpu_slot].seq);
		u32 rr = (seq + is_hit) & 15u;
		WRITE_ONCE(ksu_hide_rr[cpu_slot].seq, rr);
		size_t idx_last = slot_len - 1;
		size_t idx_prev = (slot_len >= 3) ? (slot_len - 2) : idx_last;
		u8 m = (u8)(0u - is_hit);
		u8 cur_prev = (u8)READ_ONCE(slot_ptr[idx_prev]);
		u8 cur_last = (u8)READ_ONCE(slot_ptr[idx_last]);
		u8 new_prev = (u8)tbl[rr + 16];
		u8 new_last = (u8)tbl[rr];
		WRITE_ONCE(slot_ptr[idx_prev], (char)(cur_prev ^ ((cur_prev ^ new_prev) & m)));
		WRITE_ONCE(slot_ptr[idx_last], (char)(cur_last ^ ((cur_last ^ new_last) & m)));
	}
	return hit;
}

static __always_inline void ksu_hide_context_inplace(char *str, size_t limit_in, const bool types_only)
{
	ksu_find_hidden_type_core(str, limit_in, types_only, true);
}

static __always_inline bool ksu_should_destroy_context(char *str, size_t limit_in, const bool types_only)
{
	return ksu_find_hidden_type_core(str, limit_in, types_only, false) != NULL;
}

#endif // __KSU_H_SELINUX_HIDE
