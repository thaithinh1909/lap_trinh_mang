package com.hybridp2p.server;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;

/**
 * Entry point for the central coordination server.
 */
public class ServerMain {

    public static void main(String[] args) {
        HybridP2PServer server = new HybridP2PServer();
        CountDownLatch shutdownLatch = new CountDownLatch(1);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            server.stop();
            shutdownLatch.countDown();
        }, "server-shutdown-hook"));

        try {
            server.start();
            shutdownLatch.await();
        } catch (IOException e) {
            System.err.println("[Server] Failed to start server: " + e.getMessage());
            e.printStackTrace();
            System.exit(1);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            server.stop();
        }
    }
}
