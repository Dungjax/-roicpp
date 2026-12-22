package com.dungjax.roicpp.toolchain

/**
 * Header-only C++17 2D Graphics & Touch SDK automatically placed at $PREFIX/include/roicpp/gfx.hpp.
 * Communicates with RoiCpp's native GraphicsRunnerActivity over a shared mmap RGBA8888 framebuffer
 * and a localhost TCP control socket (no X11, Wayland, or root required).
 */
object RoiCppGfxSdk {

    val HEADER_CPP17: String = """
#pragma once

#include <arpa/inet.h>
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <fcntl.h>
#include <netinet/in.h>
#include <sys/mman.h>
#include <sys/socket.h>
#include <unistd.h>
#include <vector>

namespace roicpp::gfx {

enum class EventType : uint32_t {
    None = 0,
    TouchDown = 1,
    TouchMove = 2,
    TouchUp = 3,
    Quit = 4
};

struct Event {
    EventType type = EventType::None;
    float x = 0.0f;
    float y = 0.0f;
};

struct Color {
    uint8_t r = 255;
    uint8_t g = 255;
    uint8_t b = 255;
    uint8_t a = 255;

    constexpr uint32_t toRgba() const {
        return static_cast<uint32_t>(r) |
               (static_cast<uint32_t>(g) << 8) |
               (static_cast<uint32_t>(b) << 16) |
               (static_cast<uint32_t>(a) << 24);
    }
};

class Window {
public:
    Window(int fallbackWidth = 720, int fallbackHeight = 1280) {
        const char* fbPath = std::getenv("ROICPP_GFX_FB");
        const char* portStr = std::getenv("ROICPP_GFX_PORT");
        const char* wStr = std::getenv("ROICPP_GFX_WIDTH");
        const char* hStr = std::getenv("ROICPP_GFX_HEIGHT");

        width_ = wStr ? std::max(1, std::atoi(wStr)) : fallbackWidth;
        height_ = hStr ? std::max(1, std::atoi(hStr)) : fallbackHeight;
        fbBytes_ = static_cast<size_t>(width_) * static_cast<size_t>(height_) * 4;

        if (fbPath && portStr) {
            fd_ = ::open(fbPath, O_RDWR);
            if (fd_ >= 0) {
                void* mapped = ::mmap(nullptr, fbBytes_, PROT_READ | PROT_WRITE, MAP_SHARED, fd_, 0);
                if (mapped != MAP_FAILED) {
                    pixels_ = static_cast<uint32_t*>(mapped);
                    isMapped_ = true;
                }
            }
            int port = std::atoi(portStr);
            if (port > 0) {
                sock_ = ::socket(AF_INET, SOCK_STREAM, 0);
                if (sock_ >= 0) {
                    sockaddr_in addr{};
                    addr.sin_family = AF_INET;
                    addr.sin_port = htons(static_cast<uint16_t>(port));
                    addr.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
                    if (::connect(sock_, reinterpret_cast<sockaddr*>(&addr), sizeof(addr)) == 0) {
                        int flags = ::fcntl(sock_, F_GETFL, 0);
                        ::fcntl(sock_, F_SETFL, flags | O_NONBLOCK);
                    } else {
                        ::close(sock_);
                        sock_ = -1;
                    }
                }
            }
        }

        if (!isMapped_) {
            localBuffer_.assign(static_cast<size_t>(width_) * static_cast<size_t>(height_), 0xFF000000u);
            pixels_ = localBuffer_.data();
        }
    }

    ~Window() {
        if (isMapped_ && pixels_) {
            ::munmap(pixels_, fbBytes_);
        }
        if (fd_ >= 0) ::close(fd_);
        if (sock_ >= 0) ::close(sock_);
    }

    Window(const Window&) = delete;
    Window& operator=(const Window&) = delete;

    int width() const { return width_; }
    int height() const { return height_; }
    bool isConnected() const { return isMapped_ && sock_ >= 0; }
    bool shouldClose() const { return quitRequested_; }
    uint32_t* data() { return pixels_; }

    void clear(uint8_t r, uint8_t g, uint8_t b, uint8_t a = 255) {
        uint32_t c = Color{r, g, b, a}.toRgba();
        size_t total = static_cast<size_t>(width_) * static_cast<size_t>(height_);
        std::fill_n(pixels_, total, c);
    }

    void clear(Color c) { clear(c.r, c.g, c.b, c.a); }

    void setPixel(int x, int y, Color c) {
        if (x < 0 || y < 0 || x >= width_ || y >= height_) return;
        pixels_[static_cast<size_t>(y) * static_cast<size_t>(width_) + static_cast<size_t>(x)] = c.toRgba();
    }

    void fillRect(int x, int y, int w, int h, Color c) {
        int x0 = std::max(0, x);
        int y0 = std::max(0, y);
        int x1 = std::min(width_, x + w);
        int y1 = std::min(height_, y + h);
        uint32_t packed = c.toRgba();
        for (int py = y0; py < y1; ++py) {
            uint32_t* row = pixels_ + static_cast<size_t>(py) * static_cast<size_t>(width_);
            std::fill(row + x0, row + x1, packed);
        }
    }

    void fillCircle(int cx, int cy, int radius, Color c) {
        int r2 = radius * radius;
        int y0 = std::max(0, cy - radius);
        int y1 = std::min(height_ - 1, cy + radius);
        uint32_t packed = c.toRgba();
        for (int y = y0; y <= y1; ++y) {
            int dy = y - cy;
            int dx = static_cast<int>(std::sqrt(static_cast<double>(r2 - dy * dy)));
            int x0 = std::max(0, cx - dx);
            int x1 = std::min(width_ - 1, cx + dx);
            uint32_t* row = pixels_ + static_cast<size_t>(y) * static_cast<size_t>(width_);
            std::fill(row + x0, row + x1 + 1, packed);
        }
    }

    void drawLine(int x0, int y0, int x1, int y1, Color c) {
        int dx = std::abs(x1 - x0), sx = x0 < x1 ? 1 : -1;
        int dy = -std::abs(y1 - y0), sy = y0 < y1 ? 1 : -1;
        int err = dx + dy;
        while (true) {
            setPixel(x0, y0, c);
            if (x0 == x1 && y0 == y1) break;
            int e2 = 2 * err;
            if (e2 >= dy) { err += dy; x0 += sx; }
            if (e2 <= dx) { err += dx; y0 += sy; }
        }
    }

    std::vector<Event> pollEvents() {
        std::vector<Event> events;
        if (sock_ < 0) return events;
        struct RawEvt {
            uint32_t type;
            float x;
            float y;
        };
        RawEvt pkt{};
        while (true) {
            ssize_t n = ::recv(sock_, &pkt, sizeof(pkt), MSG_PEEK);
            if (n < static_cast<ssize_t>(sizeof(pkt))) break;
            n = ::recv(sock_, &pkt, sizeof(pkt), 0);
            if (n != static_cast<ssize_t>(sizeof(pkt))) break;
            Event ev{static_cast<EventType>(pkt.type), pkt.x, pkt.y};
            if (ev.type == EventType::Quit) quitRequested_ = true;
            events.push_back(ev);
        }
        return events;
    }

    void present() {
        if (sock_ < 0) {
            // Headless fallback (e.g. run from CLI)
            ::usleep(16000);
            return;
        }
        uint32_t cmd = 1u; // PRESENT
        ::send(sock_, &cmd, sizeof(cmd), MSG_NOSIGNAL);
        ::usleep(16000); // ~60 FPS pacing
    }

private:
    int width_ = 0;
    int height_ = 0;
    size_t fbBytes_ = 0;
    int fd_ = -1;
    int sock_ = -1;
    bool isMapped_ = false;
    bool quitRequested_ = false;
    uint32_t* pixels_ = nullptr;
    std::vector<uint32_t> localBuffer_;
};

} // namespace roicpp::gfx
""".trimIndent() + "\n"
}
