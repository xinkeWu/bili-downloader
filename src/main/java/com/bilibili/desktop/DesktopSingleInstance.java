package com.bilibili.desktop;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;

/**
 * 桌面端单实例：避免关窗进托盘后再次双击启动第二个进程导致端口冲突。
 */
final class DesktopSingleInstance {

    private static final int SIGNAL_PORT = 59998;

    private static FileChannel lockChannel;
    private static FileLock instanceLock;
    private static Thread signalThread;

    private DesktopSingleInstance() {
    }

    /** @return true 表示当前进程应继续启动；false 表示已有实例在运行 */
    static boolean tryAcquire() {
        try {
            Path lockFile = lockFilePath();
            Files.createDirectories(lockFile.getParent());
            lockChannel = FileChannel.open(
                    lockFile,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.READ,
                    StandardOpenOption.WRITE);
            instanceLock = lockChannel.tryLock();
            if (instanceLock == null) {
                closeLockQuietly();
                return false;
            }
            return true;
        } catch (Exception e) {
            closeLockQuietly();
            return true;
        }
    }

    static void notifyRunningInstance() {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", SIGNAL_PORT), 800);
            socket.getOutputStream().write('S');
            socket.getOutputStream().flush();
        } catch (IOException ignored) {
        }
    }

    static void startSignalServer(Runnable onShowRequest) {
        signalThread = new Thread(() -> {
            try (ServerSocket server = new ServerSocket(SIGNAL_PORT, 1, InetAddress.getByName("127.0.0.1"))) {
                while (!Thread.currentThread().isInterrupted()) {
                    try (Socket client = server.accept()) {
                        if (onShowRequest != null) {
                            onShowRequest.run();
                        }
                    } catch (IOException ignored) {
                    }
                }
            } catch (IOException ignored) {
            }
        }, "desktop-single-instance");
        signalThread.setDaemon(true);
        signalThread.start();
    }

    static void release() {
        if (signalThread != null) {
            signalThread.interrupt();
            signalThread = null;
        }
        closeLockQuietly();
    }

    private static Path lockFilePath() {
        String localAppData = System.getenv("LOCALAPPDATA");
        if (localAppData != null && !localAppData.isEmpty()) {
            return Paths.get(localAppData, "bili-downloader", "app.lock");
        }
        return Paths.get(System.getProperty("user.home"), ".bili-downloader", "app.lock");
    }

    private static void closeLockQuietly() {
        try {
            if (instanceLock != null) {
                instanceLock.release();
                instanceLock = null;
            }
        } catch (Exception ignored) {
        }
        try {
            if (lockChannel != null) {
                lockChannel.close();
                lockChannel = null;
            }
        } catch (Exception ignored) {
        }
    }
}
