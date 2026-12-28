package com.bilibili.desktop;

import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.POINT;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiPredicate;

/** Watches system-wide mouse presses while the tray popup is visible. */
final class OutsideClickWatcher {
    private static final int VK_LBUTTON = 0x01;
    private static final int VK_RBUTTON = 0x02;
    private static final int VK_MBUTTON = 0x04;

    private final AtomicBoolean running = new AtomicBoolean();
    private Thread thread;

    synchronized void start(BiPredicate<Integer, Integer> isInsidePopup, Runnable onOutsideClick) {
        stop();
        running.set(true);
        thread = new Thread(() -> {
            boolean wasDown = false;
            POINT point = new POINT();
            while (running.get()) {
                boolean down = isDown(VK_LBUTTON) || isDown(VK_RBUTTON) || isDown(VK_MBUTTON);
                if (down && !wasDown && User32.INSTANCE.GetCursorPos(point)) {
                    int x = point.x;
                    int y = point.y;
                    if (!isInsidePopup.test(x, y)) {
                        onOutsideClick.run();
                        break;
                    }
                }
                wasDown = down;
                try { Thread.sleep(35); } catch (InterruptedException ignored) { break; }
            }
            running.set(false);
        }, "tray-popup-outside-click");
        thread.setDaemon(true);
        thread.start();
    }

    synchronized void stop() {
        running.set(false);
        if (thread != null) thread.interrupt();
        thread = null;
    }

    private boolean isDown(int button) {
        return (User32.INSTANCE.GetAsyncKeyState(button) & 0x8000) != 0;
    }
}
