package com.bilibili.desktop;

public class DesktopLauncher {
    public static void main(String[] args) {
        DesktopCrashLog.install();
        if (!DesktopSingleInstance.tryAcquire()) {
            DesktopSingleInstance.notifyRunningInstance();
            return;
        }
        try {
            javafx.application.Application.launch(DesktopWindowApp.class, args);
        } catch (Throwable t) {
            DesktopCrashLog.write("Application.launch failed", t);
            throw t;
        } finally {
            DesktopSingleInstance.release();
        }
    }
}

