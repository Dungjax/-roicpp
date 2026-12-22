#include <jni.h>
#include <android/log.h>

#include <cerrno>
#include <csignal>
#include <cstdlib>
#include <cstring>
#include <ctime>
#include <dirent.h>
#include <fcntl.h>
#include <string>
#include <sys/ioctl.h>
#include <sys/resource.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <termios.h>
#include <unistd.h>
#include <vector>

#define LOG_TAG "RoiCppPty"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

std::vector<std::string> jstringArrayToVector(JNIEnv* env, jobjectArray array) {
    std::vector<std::string> result;
    if (array == nullptr) return result;
    jsize len = env->GetArrayLength(array);
    result.reserve(static_cast<size_t>(len));
    for (jsize i = 0; i < len; ++i) {
        auto jstr = static_cast<jstring>(env->GetObjectArrayElement(array, i));
        if (jstr != nullptr) {
            const char* chars = env->GetStringUTFChars(jstr, nullptr);
            if (chars != nullptr) {
                result.emplace_back(chars);
                env->ReleaseStringUTFChars(jstr, chars);
            }
            env->DeleteLocalRef(jstr);
        }
    }
    return result;
}

std::string jstringToString(JNIEnv* env, jstring jstr) {
    if (jstr == nullptr) return {};
    const char* chars = env->GetStringUTFChars(jstr, nullptr);
    if (chars == nullptr) return {};
    std::string out(chars);
    env->ReleaseStringUTFChars(jstr, chars);
    return out;
}

void closeInheritedFds(int keepUpToFd) {
    DIR* dir = opendir("/proc/self/fd");
    if (dir != nullptr) {
        int dirFd = dirfd(dir);
        struct dirent* entry = nullptr;
        while ((entry = readdir(dir)) != nullptr) {
            char* endPtr = nullptr;
            long fd = strtol(entry->d_name, &endPtr, 10);
            if (endPtr != entry->d_name && *endPtr == '\0' && fd > keepUpToFd && fd != dirFd) {
                close(static_cast<int>(fd));
            }
        }
        closedir(dir);
    } else {
        long maxFd = sysconf(_SC_OPEN_MAX);
        if (maxFd < 0 || maxFd > 4096) maxFd = 1024;
        for (int fd = keepUpToFd + 1; fd < maxFd; ++fd) {
            close(fd);
        }
    }
}

long long monotonicNowMs() {
    struct timespec ts{};
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return static_cast<long long>(ts.tv_sec) * 1000LL + (ts.tv_nsec / 1000000LL);
}

long long timevalToMs(const struct timeval& tv) {
    return static_cast<long long>(tv.tv_sec) * 1000LL + (tv.tv_usec / 1000LL);
}

}  // namespace

extern "C" {

JNIEXPORT jintArray JNICALL
Java_com_dungjax_roicpp_pty_NativePty_nativeCreatePtyProcess(
    JNIEnv* env,
    jobject /* thiz */,
    jstring jCmd,
    jstring jCwd,
    jobjectArray jArgv,
    jobjectArray jEnvp,
    jint rows,
    jint cols
) {
    std::string cmd = jstringToString(env, jCmd);
    std::string cwd = jstringToString(env, jCwd);
    std::vector<std::string> argvStrings = jstringArrayToVector(env, jArgv);
    std::vector<std::string> envpStrings = jstringArrayToVector(env, jEnvp);

    int masterFd = posix_openpt(O_RDWR | O_NOCTTY);
    if (masterFd < 0) {
        LOGE("posix_openpt failed: %s", strerror(errno));
        return nullptr;
    }

    if (grantpt(masterFd) != 0 || unlockpt(masterFd) != 0) {
        LOGE("grantpt/unlockpt failed: %s", strerror(errno));
        close(masterFd);
        return nullptr;
    }

    char slaveName[128] = {0};
    if (ptsname_r(masterFd, slaveName, sizeof(slaveName)) != 0) {
        LOGE("ptsname_r failed: %s", strerror(errno));
        close(masterFd);
        return nullptr;
    }

    struct winsize ws{};
    ws.ws_row = static_cast<unsigned short>(rows > 0 ? rows : 24);
    ws.ws_col = static_cast<unsigned short>(cols > 0 ? cols : 80);
    ioctl(masterFd, TIOCSWINSZ, &ws);

    // Prepare C arrays before fork (async-signal-safe child execution)
    std::vector<char*> argvPtrs;
    argvPtrs.reserve(argvStrings.size() + 2);
    if (argvStrings.empty()) {
        argvPtrs.push_back(const_cast<char*>(cmd.c_str()));
    } else {
        for (auto& s : argvStrings) {
            argvPtrs.push_back(const_cast<char*>(s.c_str()));
        }
    }
    argvPtrs.push_back(nullptr);

    std::vector<char*> envpPtrs;
    envpPtrs.reserve(envpStrings.size() + 1);
    for (auto& s : envpStrings) {
        envpPtrs.push_back(const_cast<char*>(s.c_str()));
    }
    envpPtrs.push_back(nullptr);

    pid_t pid = fork();
    if (pid < 0) {
        LOGE("fork failed: %s", strerror(errno));
        close(masterFd);
        return nullptr;
    }

    if (pid == 0) {
        // Child process
        sigset_t emptySet;
        sigemptyset(&emptySet);
        sigprocmask(SIG_SETMASK, &emptySet, nullptr);
        signal(SIGINT, SIG_DFL);
        signal(SIGQUIT, SIG_DFL);
        signal(SIGTERM, SIG_DFL);
        signal(SIGCHLD, SIG_DFL);
        signal(SIGPIPE, SIG_DFL);

        setsid();

        int slaveFd = open(slaveName, O_RDWR);
        if (slaveFd < 0) {
            _exit(126);
        }

        ioctl(slaveFd, TIOCSCTTY, 0);
        ioctl(slaveFd, TIOCSWINSZ, &ws);

        struct termios tios{};
        if (tcgetattr(slaveFd, &tios) == 0) {
            tios.c_iflag |= IUTF8;
            tcsetattr(slaveFd, TCSANOW, &tios);
        }

        dup2(slaveFd, STDIN_FILENO);
        dup2(slaveFd, STDOUT_FILENO);
        dup2(slaveFd, STDERR_FILENO);

        if (slaveFd > STDERR_FILENO) {
            close(slaveFd);
        }
        close(masterFd);
        closeInheritedFds(STDERR_FILENO);

        if (!cwd.empty()) {
            if (chdir(cwd.c_str()) != 0) {
                // Keep running even if cwd fails, shell will report
            }
        }

        execve(cmd.c_str(), argvPtrs.data(), envpPtrs.data());
        _exit(127);
    }

    // Parent process
    int flags = fcntl(masterFd, F_GETFD);
    if (flags >= 0) {
        fcntl(masterFd, F_SETFD, flags | FD_CLOEXEC);
    }

    jint resultPair[2] = {static_cast<jint>(pid), static_cast<jint>(masterFd)};
    jintArray out = env->NewIntArray(2);
    if (out == nullptr) {
        close(masterFd);
        return nullptr;
    }
    env->SetIntArrayRegion(out, 0, 2, resultPair);
    return out;
}

JNIEXPORT jint JNICALL
Java_com_dungjax_roicpp_pty_NativePty_nativeResizePty(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jint masterFd,
    jint rows,
    jint cols
) {
    if (masterFd < 0) return -1;
    struct winsize ws{};
    ws.ws_row = static_cast<unsigned short>(rows > 0 ? rows : 24);
    ws.ws_col = static_cast<unsigned short>(cols > 0 ? cols : 80);
    return ioctl(masterFd, TIOCSWINSZ, &ws);
}

JNIEXPORT jint JNICALL
Java_com_dungjax_roicpp_pty_NativePty_nativeSendSignal(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jint pid,
    jint sig
) {
    if (pid <= 0) return -1;
    int res = kill(-pid, sig);
    if (res != 0) {
        res = kill(pid, sig);
    }
    return res;
}

JNIEXPORT jint JNICALL
Java_com_dungjax_roicpp_pty_NativePty_nativeWaitFor(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jint pid
) {
    if (pid <= 0) return -1;
    int status = 0;
    pid_t ret;
    do {
        ret = waitpid(static_cast<pid_t>(pid), &status, 0);
    } while (ret < 0 && errno == EINTR);

    if (ret < 0) return -1;
    if (WIFEXITED(status)) return WEXITSTATUS(status);
    if (WIFSIGNALED(status)) return -WTERMSIG(status);
    return -1;
}

JNIEXPORT void JNICALL
Java_com_dungjax_roicpp_pty_NativePty_nativeCloseFd(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jint fd
) {
    if (fd >= 0) {
        close(fd);
    }
}

/**
 * Runs a binary with file-redirected stdin/stdout/stderr, enforces wall timeout,
 * and measures CPU time + peak RSS memory using wait4(2).
 *
 * Returns jlongArray[6]:
 *   [0] exitCode (0..255, or -1 if signaled/failed)
 *   [1] termSignal (0 if exited normally, >0 if killed by signal)
 *   [2] wallTimeMs
 *   [3] cpuTimeMs
 *   [4] peakRssKb
 *   [5] timedOut (1 if timed out, 0 otherwise)
 */
JNIEXPORT jlongArray JNICALL
Java_com_dungjax_roicpp_pty_NativePty_nativeRunMeasuredProcess(
    JNIEnv* env,
    jobject /* thiz */,
    jstring jCmd,
    jstring jCwd,
    jobjectArray jArgv,
    jobjectArray jEnvp,
    jstring jStdinPath,
    jstring jStdoutPath,
    jstring jStderrPath,
    jlong timeoutMs,
    jlong memoryLimitKb
) {
    std::string cmd = jstringToString(env, jCmd);
    std::string cwd = jstringToString(env, jCwd);
    std::string stdinPath = jstringToString(env, jStdinPath);
    std::string stdoutPath = jstringToString(env, jStdoutPath);
    std::string stderrPath = jstringToString(env, jStderrPath);
    std::vector<std::string> argvStrings = jstringArrayToVector(env, jArgv);
    std::vector<std::string> envpStrings = jstringArrayToVector(env, jEnvp);

    std::vector<char*> argvPtrs;
    argvPtrs.reserve(argvStrings.size() + 2);
    if (argvStrings.empty()) {
        argvPtrs.push_back(const_cast<char*>(cmd.c_str()));
    } else {
        for (auto& s : argvStrings) argvPtrs.push_back(const_cast<char*>(s.c_str()));
    }
    argvPtrs.push_back(nullptr);

    std::vector<char*> envpPtrs;
    envpPtrs.reserve(envpStrings.size() + 1);
    for (auto& s : envpStrings) envpPtrs.push_back(const_cast<char*>(s.c_str()));
    envpPtrs.push_back(nullptr);

    long long startMs = monotonicNowMs();
    pid_t pid = fork();
    if (pid < 0) {
        return nullptr;
    }

    if (pid == 0) {
        setpgid(0, 0);

        if (!stdinPath.empty()) {
            int fdIn = open(stdinPath.c_str(), O_RDONLY);
            if (fdIn >= 0) {
                dup2(fdIn, STDIN_FILENO);
                close(fdIn);
            }
        }
        if (!stdoutPath.empty()) {
            int fdOut = open(stdoutPath.c_str(), O_WRONLY | O_CREAT | O_TRUNC, 0644);
            if (fdOut >= 0) {
                dup2(fdOut, STDOUT_FILENO);
                close(fdOut);
            }
        }
        if (!stderrPath.empty()) {
            int fdErr = open(stderrPath.c_str(), O_WRONLY | O_CREAT | O_TRUNC, 0644);
            if (fdErr >= 0) {
                dup2(fdErr, STDERR_FILENO);
                close(fdErr);
            }
        }

        closeInheritedFds(STDERR_FILENO);

        if (memoryLimitKb > 0) {
            struct rlimit rl{};
            rlim_t bytes = static_cast<rlim_t>(memoryLimitKb) * 1024ULL;
            rl.rlim_cur = bytes;
            rl.rlim_max = bytes;
            setrlimit(RLIMIT_AS, &rl);
        }

        if (!cwd.empty()) {
            (void)chdir(cwd.c_str());
        }

        execve(cmd.c_str(), argvPtrs.data(), envpPtrs.data());
        _exit(127);
    }

    int status = 0;
    struct rusage usage{};
    bool timedOut = false;
    pid_t waited = 0;

    while (true) {
        waited = wait4(pid, &status, WNOHANG, &usage);
        if (waited == pid || waited < 0) {
            break;
        }
        long long elapsed = monotonicNowMs() - startMs;
        if (timeoutMs > 0 && elapsed >= timeoutMs) {
            timedOut = true;
            kill(-pid, SIGKILL);
            kill(pid, SIGKILL);
            wait4(pid, &status, 0, &usage);
            break;
        }
        usleep(5000);  // 5ms poll granularity
    }

    long long wallTimeMs = monotonicNowMs() - startMs;
    long long cpuTimeMs = timevalToMs(usage.ru_utime) + timevalToMs(usage.ru_stime);
    long long peakRssKb = static_cast<long long>(usage.ru_maxrss);

    long long exitCode = -1;
    long long termSignal = 0;
    if (WIFEXITED(status)) {
        exitCode = WEXITSTATUS(status);
    } else if (WIFSIGNALED(status)) {
        termSignal = WTERMSIG(status);
    }

    jlong metrics[6] = {
        exitCode,
        termSignal,
        wallTimeMs,
        cpuTimeMs,
        peakRssKb,
        timedOut ? 1LL : 0LL
    };

    jlongArray out = env->NewLongArray(6);
    if (out != nullptr) {
        env->SetLongArrayRegion(out, 0, 6, metrics);
    }
    return out;
}

}  // extern "C"
