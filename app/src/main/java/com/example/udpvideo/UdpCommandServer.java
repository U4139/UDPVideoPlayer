package com.example.udpvideo;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;

/**
 * UDP 命令接收服务线程。
 *
 * 监听本地指定端口接收控制命令（PLAY / STOP / PAUSE / RESUME / PING），
 * 并通过同一 socket 向设定的远端 IP:端口 回传状态数据。
 */
public class UdpCommandServer extends Thread {

    public interface Listener {
        /** 收到一条控制命令。raw 为原始内容，cmd 为大写命令字，arg 为命令参数。在服务线程中被调用。 */
        void onCommand(String raw, String cmd, String arg);

        /** 服务异常（例如端口被占用）。 */
        void onServerError(String message);
    }

    private final int listenPort;
    private final InetAddress replyAddr;
    private final int replyPort;
    private final Listener listener;

    private volatile boolean running = true;
    private DatagramSocket socket;

    public UdpCommandServer(int listenPort, InetAddress replyAddr, int replyPort, Listener listener) {
        this.listenPort = listenPort;
        this.replyAddr = replyAddr;
        this.replyPort = replyPort;
        this.listener = listener;
    }

    @Override
    public void run() {
        try {
            socket = new DatagramSocket(listenPort);
            byte[] buf = new byte[8192];
            while (running) {
                DatagramPacket packet = new DatagramPacket(buf, buf.length);
                socket.receive(packet);
                String msg = new String(packet.getData(), packet.getOffset(), packet.getLength(), StandardCharsets.UTF_8).trim();
                if (msg.isEmpty()) {
                    continue;
                }
                String cmd = msg;
                String arg = "";
                int sp = msg.indexOf(' ');
                if (sp >= 0) {
                    cmd = msg.substring(0, sp).trim();
                    arg = msg.substring(sp + 1).trim();
                }
                cmd = cmd.toUpperCase();
                final String fCmd = cmd;
                final String fArg = arg;
                listener.onCommand(msg, fCmd, fArg);
            }
        } catch (Exception e) {
            if (running && listener != null) {
                listener.onServerError(e.getMessage());
            }
        } finally {
            close();
        }
    }

    /** 向配置的远端 IP:端口 发送一条状态数据。内部使用子线程发送，避免主线程网络操作异常。 */
    public synchronized void send(final String text) {
        new Thread(() -> {
            try {
                if (socket == null || socket.isClosed()) {
                    return;
                }
                byte[] data = text.getBytes(StandardCharsets.UTF_8);
                DatagramPacket p = new DatagramPacket(data, data.length, replyAddr, replyPort);
                socket.send(p);
            } catch (Exception ignored) {
                // 回传失败不影响主流程
            }
        }).start();
    }

    public synchronized void close() {
        running = false;
        try {
            if (socket != null) {
                socket.close();
            }
        } catch (Exception ignored) {
        }
    }
}
