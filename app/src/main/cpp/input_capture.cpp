#include <linux/input.h>
#include <fcntl.h>
#include <unistd.h>
#include <sys/ioctl.h>
#include <sys/select.h>
#include <signal.h>
#include <cstdio>
#include <cstring>
#include <string>
#include <vector>
#include <dirent.h>
#include <cerrno>

static volatile sig_atomic_t keep_running = 1;
static void on_signal(int) { keep_running = 0; }

struct Device {
    std::string path, name;
    bool rel_xy=false, buttons=false, wheel=false;
};

static bool bit(unsigned int n, unsigned long *a) {
    return (a[n / (8 * sizeof(unsigned long))] >> (n % (8 * sizeof(unsigned long)))) & 1UL;
}

static std::vector<Device> scan() {
    std::vector<Device> out;
    DIR *dir = opendir("/dev/input");
    if (!dir) { fprintf(stderr, "INPUT_DIR_ERROR: %s\n", strerror(errno)); return out; }
    dirent *e;
    while ((e = readdir(dir))) {
        if (strncmp(e->d_name, "event", 5)) continue;
        Device d;
        d.path = std::string("/dev/input/") + e->d_name;
        int fd = open(d.path.c_str(), O_RDONLY | O_NONBLOCK);
        if (fd < 0) continue;

        char name[256] = {};
        ioctl(fd, EVIOCGNAME(sizeof(name)), name);
        d.name = name;

        unsigned long ev[(EV_MAX/(8*sizeof(unsigned long)))+1] = {};
        unsigned long rel[(REL_MAX/(8*sizeof(unsigned long)))+1] = {};
        unsigned long key[(KEY_MAX/(8*sizeof(unsigned long)))+1] = {};
        ioctl(fd, EVIOCGBIT(0, sizeof(ev)), ev);
        ioctl(fd, EVIOCGBIT(EV_REL, sizeof(rel)), rel);
        ioctl(fd, EVIOCGBIT(EV_KEY, sizeof(key)), key);

        d.rel_xy = bit(EV_REL, ev) && bit(REL_X, rel) && bit(REL_Y, rel);
        d.buttons = bit(EV_KEY, ev) && bit(BTN_LEFT, key) && bit(BTN_RIGHT, key);
        d.wheel = bit(EV_REL, ev) && (bit(REL_WHEEL, rel) || bit(REL_WHEEL_HI_RES, rel));
        if (d.rel_xy || d.buttons || d.wheel) out.push_back(d);
        close(fd);
    }
    closedir(dir);
    return out;
}

static void list_devices() {
    auto ds = scan();
    printf("INPUT_DEVICE_COUNT=%zu\n", ds.size());
    for (const auto &d : ds)
        printf("DEVICE path=%s name=\"%s\" rel_xy=%d buttons=%d wheel=%d\n",
               d.path.c_str(), d.name.c_str(), d.rel_xy, d.buttons, d.wheel);
    fflush(stdout);
}

static int capture(const std::string &path) {
    int fd = open(path.c_str(), O_RDONLY);
    if (fd < 0) { fprintf(stderr, "OPEN_ERROR %s: %s\n", path.c_str(), strerror(errno)); return 2; }
    if (ioctl(fd, EVIOCGRAB, 1) < 0) {
        fprintf(stderr, "GRAB_ERROR %s: %s\n", path.c_str(), strerror(errno));
        close(fd); return 3;
    }
    printf("CAPTURE_STARTED path=%s\n", path.c_str());
    fflush(stdout);
    signal(SIGTERM, on_signal);
    signal(SIGINT, on_signal);

    while (keep_running) {
        fd_set set; FD_ZERO(&set); FD_SET(fd, &set);
        timeval timeout{0, 250000};
        int r = select(fd + 1, &set, nullptr, nullptr, &timeout);
        if (r < 0) { if (errno == EINTR) continue; break; }
        if (!r) continue;

        input_event ev{};
        ssize_t n = read(fd, &ev, sizeof(ev));
        if (n < 0) { if (errno == EINTR || errno == EAGAIN) continue; break; }
        if (n != sizeof(ev)) continue;
        if (ev.type == EV_SYN) continue;

        const char *type = ev.type == EV_KEY ? "KEY" : ev.type == EV_REL ? "REL" : "OTHER";
        printf("EVENT type=%s code=%u value=%d\n", type, ev.code, ev.value);
        fflush(stdout);
    }

    ioctl(fd, EVIOCGRAB, 0);
    close(fd);
    printf("CAPTURE_STOPPED grab_released=1\n");
    fflush(stdout);
    return 0;
}

int main(int argc, char **argv) {
    if (argc == 2 && !strcmp(argv[1], "--list")) { list_devices(); return 0; }
    if (argc == 2 && !strcmp(argv[1], "--capture-auto")) {
        auto ds = scan();
        for (const auto &d : ds)
            if (d.rel_xy && d.buttons && d.name.find("Logitech") != std::string::npos)
                return capture(d.path);
        for (const auto &d : ds)
            if (d.rel_xy && d.buttons) return capture(d.path);
        fprintf(stderr, "MOUSE_NOT_FOUND: uygun REL_X/REL_Y + BTN_LEFT/BTN_RIGHT cihazı bulunamadı.\n");
        list_devices();
        return 4;
    }
    fprintf(stderr, "Usage: input_capture --list | --capture-auto\n");
    return 1;
}
