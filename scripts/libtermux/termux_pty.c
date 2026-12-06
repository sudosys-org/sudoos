// SudoOS's own build of libtermux.so: the PTY JNI used by Termux's
// terminal-emulator library (com.termux.terminal.JNI). The prebuilt one in the
// terminal-emulator AAR is 4 KB page-aligned, which Google Play rejects, so the
// Play build ships this one, linked with 16 KB pages (scripts/build-libtermux.sh).
//
// Java side (terminal-emulator v0.118.1):
//   static native int  createSubprocess(String cmd, String cwd, String[] args,
//                                       String[] env, int[] processId, int rows, int columns)
//   static native void setPtyWindowSize(int fd, int rows, int columns)
//   static native int  waitFor(int pid)
//   static native void close(int fd)

#define _GNU_SOURCE
#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <jni.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/wait.h>
#include <termios.h>
#include <unistd.h>

static int throw_runtime(JNIEnv *env, const char *message) {
    jclass cls = (*env)->FindClass(env, "java/lang/RuntimeException");
    if (cls) (*env)->ThrowNew(env, cls, message);
    return -1;
}

// Copies a Java String[] into a NULL-terminated, malloc'd char*[] (NULL if the array is null).
static char **to_cstrings(JNIEnv *env, jobjectArray array) {
    if (!array) return NULL;
    jsize n = (*env)->GetArrayLength(env, array);
    char **out = calloc((size_t)n + 1, sizeof(char *));
    if (!out) return NULL;
    for (jsize i = 0; i < n; i++) {
        jstring s = (jstring)(*env)->GetObjectArrayElement(env, array, i);
        const char *utf = s ? (*env)->GetStringUTFChars(env, s, NULL) : NULL;
        out[i] = strdup(utf ? utf : "");
        if (utf) (*env)->ReleaseStringUTFChars(env, s, utf);
        if (s) (*env)->DeleteLocalRef(env, s);
    }
    return out;
}

static void free_cstrings(char **strings) {
    if (!strings) return;
    for (char **p = strings; *p; p++) free(*p);
    free(strings);
}

static int open_pty(JNIEnv *env, int rows, int columns, char *slave_name, size_t slave_len) {
    int ptm = open("/dev/ptmx", O_RDWR | O_CLOEXEC);
    if (ptm < 0) return throw_runtime(env, "Cannot open /dev/ptmx");
    if (grantpt(ptm) || unlockpt(ptm) || ptsname_r(ptm, slave_name, slave_len)) {
        close(ptm);
        return throw_runtime(env, "Cannot grantpt()/unlockpt()/ptsname_r() on /dev/ptmx");
    }
    // UTF-8 input, and no XON/XOFF flow control so Ctrl+S/Ctrl+Q reach programs.
    struct termios tios;
    tcgetattr(ptm, &tios);
    tios.c_iflag |= IUTF8;
    tios.c_iflag &= ~(IXON | IXOFF);
    tcsetattr(ptm, TCSANOW, &tios);
    struct winsize size = {.ws_row = (unsigned short)rows, .ws_col = (unsigned short)columns};
    ioctl(ptm, TIOCSWINSZ, &size);
    return ptm;
}

JNIEXPORT jint JNICALL Java_com_termux_terminal_JNI_createSubprocess(
    JNIEnv *env, jclass clazz, jstring cmd, jstring cwd, jobjectArray args, jobjectArray env_vars,
    jintArray process_id_array, jint rows, jint columns) {
    (void)clazz;
    char slave_name[64];
    int ptm = open_pty(env, rows, columns, slave_name, sizeof(slave_name));
    if (ptm < 0) return -1;

    const char *cmd_utf = (*env)->GetStringUTFChars(env, cmd, NULL);
    const char *cwd_utf = (*env)->GetStringUTFChars(env, cwd, NULL);
    char *cmd_c = strdup(cmd_utf), *cwd_c = strdup(cwd_utf);
    (*env)->ReleaseStringUTFChars(env, cmd, cmd_utf);
    (*env)->ReleaseStringUTFChars(env, cwd, cwd_utf);
    char **argv = to_cstrings(env, args);
    char **envp = to_cstrings(env, env_vars);

    pid_t pid = fork();
    if (pid < 0) {
        free(cmd_c); free(cwd_c); free_cstrings(argv); free_cstrings(envp);
        close(ptm);
        return throw_runtime(env, "Fork failed");
    }
    if (pid > 0) {
        free(cmd_c); free(cwd_c); free_cstrings(argv); free_cstrings(envp);
        jint *pid_out = (*env)->GetIntArrayElements(env, process_id_array, NULL);
        if (pid_out) {
            pid_out[0] = (jint)pid;
            (*env)->ReleaseIntArrayElements(env, process_id_array, pid_out, 0);
        }
        return ptm;
    }

    // Child: new session with the PTY slave as its controlling terminal and stdio.
    sigset_t all;
    sigfillset(&all);
    sigprocmask(SIG_UNBLOCK, &all, NULL);
    close(ptm);
    setsid();
    int pts = open(slave_name, O_RDWR);
    if (pts < 0) _exit(1);
    dup2(pts, 0);
    dup2(pts, 1);
    dup2(pts, 2);

    // Don't leak the app's file descriptors into the shell.
    DIR *dir = opendir("/proc/self/fd");
    if (dir) {
        int dir_fd = dirfd(dir);
        struct dirent *entry;
        while ((entry = readdir(dir))) {
            int fd = atoi(entry->d_name);
            if (fd > 2 && fd != dir_fd) close(fd);
        }
        closedir(dir);
    }

    clearenv();
    if (envp)
        for (char **p = envp; *p; p++) putenv(*p);

    if (chdir(cwd_c) != 0) {
        char *message;
        if (asprintf(&message, "chdir(\"%s\")", cwd_c) == -1) message = "chdir()";
        perror(message);
        fflush(stderr);
    }
    char *fallback_argv[] = {cmd_c, NULL};
    execvp(cmd_c, argv ? argv : fallback_argv);
    char *message;
    if (asprintf(&message, "exec(\"%s\")", cmd_c) == -1) message = "exec()";
    perror(message);
    _exit(1);
}

JNIEXPORT void JNICALL Java_com_termux_terminal_JNI_setPtyWindowSize(JNIEnv *env, jclass clazz, jint fd, jint rows, jint columns) {
    (void)env; (void)clazz;
    struct winsize size = {.ws_row = (unsigned short)rows, .ws_col = (unsigned short)columns};
    ioctl(fd, TIOCSWINSZ, &size);
}

// Exit status of the process, or minus the signal number if a signal ended it.
JNIEXPORT jint JNICALL Java_com_termux_terminal_JNI_waitFor(JNIEnv *env, jclass clazz, jint pid) {
    (void)env; (void)clazz;
    int status;
    while (waitpid(pid, &status, 0) < 0) {
        if (errno != EINTR) return -1;
    }
    if (WIFEXITED(status)) return WEXITSTATUS(status);
    if (WIFSIGNALED(status)) return -WTERMSIG(status);
    return 0;
}

JNIEXPORT void JNICALL Java_com_termux_terminal_JNI_close(JNIEnv *env, jclass clazz, jint fd) {
    (void)env; (void)clazz;
    close(fd);
}
