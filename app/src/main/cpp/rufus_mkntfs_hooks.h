#ifndef RUFUS_MKNTFS_HOOKS_H
#define RUFUS_MKNTFS_HOOKS_H

#include <stddef.h>
#include <stdint.h>

struct stat;
struct ntfs_device_operations;

extern struct ntfs_device_operations rufus_ntfs_io_ops;

int rufus_mkntfs_stat(const char *path, struct stat *buf);
int rufus_check_if_mounted(const char *file, unsigned long *mnt_flags);
void rufus_mkntfs_exit(int code) __attribute__((noreturn));
void rufus_mkntfs_reset_statics(void);
int rufus_mkntfs_main(int argc, char *argv[]);

/* Prevent embedded mkntfs from replacing our JNI log handler */
#define rufus_noop_log_set_handler(x) ((void)(x))

#endif /* RUFUS_MKNTFS_HOOKS_H */
