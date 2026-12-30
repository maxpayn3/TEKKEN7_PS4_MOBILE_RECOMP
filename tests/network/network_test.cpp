// After CloseNetwork no thread can reach the internet, and everything local still works.
#include <atomic>
#include <cerrno>
#include <cstdio>
#include <cstring>
#include <netdb.h>
#include <sys/socket.h>
#include <sys/wait.h>
#include <thread>
#include <unistd.h>
#include "platform/catonix/close_network.h"

static int failed = 0;
static void Check(const char* what, bool ok) {
    if (!ok) { std::printf("FAIL: %s\n", what); failed = 1; }
}
static bool Refused(int family, int type) {
    const int s = socket(family, type, 0);
    if (s >= 0) close(s);
    return s < 0 && errno == EACCES;
}
int main() {
    const int before = socket(AF_INET, SOCK_STREAM, 0);
    Check("a socket can be made before", before >= 0);
    close(before);
    std::atomic<int> step{0};
    bool other = false;
    std::thread old{[&] { while (step == 0) usleep(1000); other = Refused(AF_INET, SOCK_DGRAM); }};
    Check("closed", Platform::Catonix::CloseNetwork());
    step = 1; old.join();
    Check("a thread from before", other);
    std::thread{[&] { other = Refused(AF_INET6, SOCK_STREAM); }}.join();
    Check("a new thread", other);
    Check("tcp", Refused(AF_INET, SOCK_STREAM));
    Check("udp 6", Refused(AF_INET6, SOCK_DGRAM));
    addrinfo* info = nullptr;
    Check("no name is looked up", getaddrinfo("localhost", "80", nullptr, &info) != 0 && !info);
    int pair[2];
    Check("local sockets", socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0 && write(pair[0], "x", 1) == 1);
    const int unix_socket = socket(AF_UNIX, SOCK_DGRAM, 0);
    Check("local socket", unix_socket >= 0);
    const pid_t child = fork();
    if (child == 0) { execl("/bin/true", "true", nullptr); _exit(9); }
    int status = -1;
    waitpid(child, &status, 0);
    Check("other programs start", status == 0);
    std::puts(failed ? "FAIL: network" : "PASS: network closed for every thread, local parts work");
    return failed;
}
