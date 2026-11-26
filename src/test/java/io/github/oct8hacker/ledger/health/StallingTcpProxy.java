package io.github.oct8hacker.ledger.health;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A TCP proxy for tests that can be frozen: after {@link #freeze()} it keeps every connection open but
 * forwards no more bytes, like a database or network that stops answering mid-conversation.
 */
final class StallingTcpProxy implements AutoCloseable {

    private final ServerSocket serverSocket;
    private final String targetHost;
    private final int targetPort;
    private final List<Socket> sockets = new CopyOnWriteArrayList<>();
    private volatile boolean frozen;

    private StallingTcpProxy(String targetHost, int targetPort) throws IOException {
        this.targetHost = targetHost;
        this.targetPort = targetPort;
        this.serverSocket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        startDaemon(this::acceptLoop);
    }

    static StallingTcpProxy start(String targetHost, int targetPort) throws IOException {
        return new StallingTcpProxy(targetHost, targetPort);
    }

    int port() {
        return serverSocket.getLocalPort();
    }

    /** From now on, no bytes pass in either direction; connections stay open. */
    void freeze() {
        frozen = true;
    }

    @Override
    public void close() throws IOException {
        serverSocket.close();
        for (Socket socket : sockets) {
            socket.close();
        }
    }

    private void acceptLoop() {
        try {
            while (!serverSocket.isClosed()) {
                Socket client = serverSocket.accept();
                Socket target = new Socket(targetHost, targetPort);
                sockets.add(client);
                sockets.add(target);
                startDaemon(() -> pump(client, target));
                startDaemon(() -> pump(target, client));
            }
        } catch (IOException ex) {
            // The proxy was closed.
        }
    }

    private void pump(Socket from, Socket to) {
        byte[] buffer = new byte[8192];
        try {
            InputStream in = from.getInputStream();
            OutputStream out = to.getOutputStream();
            int read;
            while ((read = in.read(buffer)) != -1) {
                while (frozen && !from.isClosed()) {
                    Thread.sleep(50);
                }
                out.write(buffer, 0, read);
                out.flush();
            }
        } catch (IOException ex) {
            // A socket was closed.
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private static void startDaemon(Runnable task) {
        Thread thread = new Thread(task, "stalling-tcp-proxy");
        thread.setDaemon(true);
        thread.start();
    }
}
