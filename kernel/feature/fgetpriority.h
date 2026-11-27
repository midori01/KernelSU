#ifndef __KSU_H_FGETPRIORITY
#define __KSU_H_FGETPRIORITY

#include <linux/bitmap.h>
#include <linux/cred.h>
#include <linux/kprobes.h>
#include <linux/sched.h>
#include <linux/uaccess.h>

#define FGETPRIORITY 10014

#if defined(CONFIG_ARM64) && defined(CONFIG_KPROBES) && defined(CONFIG_SECCOMP)
#define FGP_BITS 10000
#define FGP_USER_OFFSET 100000

// One bit per appid 10000..19999; UIDs outside it follow fgp_hide
static DECLARE_BITMAP(fgp_bitmap, FGP_BITS);
static bool fgp_hide;
static bool fgp_on;

// Like aerath's fgetpriority, compare appids so app UIDs of every user, SDK
// sandbox and isolated UIDs are covered; only the caller's own appid stays visible
static int fgp_find_user_pre(struct kprobe *p, struct pt_regs *regs)
{
    uid_t cuid = current_uid().val % FGP_USER_OFFSET, who = (uid_t)regs->regs[0] % FGP_USER_OFFSET;

    if (!current->seccomp.mode || cuid < 10000 || who < 10000 || cuid == who)
        return 0;
    if (who - 10000 < FGP_BITS ? test_bit(who - 10000, fgp_bitmap) : READ_ONCE(fgp_hide))
        regs->regs[0] = (uid_t)-1;
    return 0;
}

static struct kprobe fgp_kp = {
    .symbol_name = "find_user",
    .pre_handler = fgp_find_user_pre,
};

static void fgp_init(void)
{
    fgp_on = !register_kprobe(&fgp_kp);
    pr_info("fgetpriority: %s\n", fgp_on ? "init ok" : "kprobe failed");
}

static void fgp_exit(void)
{
    if (fgp_on)
        unregister_kprobe(&fgp_kp);
}

static int fgp_control(void __user *arg)
{
    u64 reply = (u64)arg;
    u32 in[2];

    if (!fgp_on || copy_from_user(in, arg, sizeof(in)))
        return -EFAULT;
    if (!in[0]) {
        WRITE_ONCE(fgp_hide, !!in[1]);
        if (in[1])
            bitmap_fill(fgp_bitmap, FGP_BITS);
        else
            bitmap_zero(fgp_bitmap, FGP_BITS);
    } else if (in[0] % FGP_USER_OFFSET - 10000 < FGP_BITS) {
        assign_bit(in[0] % FGP_USER_OFFSET - 10000, fgp_bitmap, in[1]);
    }
    return copy_to_user(arg, &reply, sizeof(reply)) ? -EFAULT : 0;
}
#else
static inline void fgp_init(void) {}
static inline void fgp_exit(void) {}
static inline int fgp_control(void __user *arg) { return -ENOSYS; }
#endif

#endif
