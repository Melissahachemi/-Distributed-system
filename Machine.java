import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.logging.*;

/**
 * Machine class - Acts as a participant in the 2PC protocol.
 * 
 * Design choices:
 * - Uses ServerSocket to listen for incoming connections from Executors
 * - Uses ThreadPool (ExecutorService) instead of creating threads manually
 * - ResourceManager handles all resource locking and transaction logic
 * - All operations are logged with IP and port information
 * 
 * ThreadPool advantages:
 * - Limits concurrent threads (avoids system overload)
 * - Reuses threads (more efficient than create/destroy)
 * - Automatic queue management for pending connections
 * - Better scalability
 * 
 * Communication protocol: Java Object Serialization over TCP sockets
 * 
 * Usage:
 * java Machine --resource "(A,3)" --resource "(B,5)" --port 12345 [--threads 10]
 */
public class Machine {
    private static final Logger LOGGER = Logger.getLogger(Machine.class.getName());
    
    private final String machineId;
    private final int port;
    private final ResourceManager resourceManager;
    private ServerSocket serverSocket;
    private volatile boolean running = true;
    
    // ThreadPool pour gérer les connexions
    private final ExecutorService threadPool;
    private final int threadPoolSize;

    /**
     * Constructeur avec taille de ThreadPool par défaut (10 threads)
     */
    public Machine(int port, List<Resource> initialResources) {
        this(port, initialResources, 10);
    }
    
    /**
     * Constructeur avec taille de ThreadPool configurable
     */
    public Machine(int port, List<Resource> initialResources, int threadPoolSize) {
        this.port = port;
        this.machineId = getLocalAddress() + ":" + port;
        this.resourceManager = new ResourceManager(initialResources);
        this.threadPoolSize = threadPoolSize;
        
        // Création du ThreadPool avec nombre fixe de threads
        this.threadPool = Executors.newFixedThreadPool(threadPoolSize);
        
        LOGGER.info("Machine initialized at " + machineId + 
                   " with ThreadPool size: " + threadPoolSize);
        LOGGER.info("Initial resources: " + resourceManager.getInventorySnapshot());
    }
    
    /**
     * Starts the machine server to listen for connections.
     */
    public void start() throws IOException {
        serverSocket = new ServerSocket(port);
        LOGGER.info("Machine listening on port " + port + 
                   " (ThreadPool with " + threadPoolSize + " threads)");
        
        while (running) {
            try {
                Socket clientSocket = serverSocket.accept();
                String clientAddress = clientSocket.getInetAddress().getHostAddress() + 
                                      ":" + clientSocket.getPort();
                LOGGER.info("Connection accepted from " + clientAddress);
                
                // Soumettre la tâche au ThreadPool au lieu de créer un nouveau Thread
                threadPool.submit(new ClientHandler(clientSocket));
                
            } catch (IOException e) {
                if (running) {
                    LOGGER.log(Level.SEVERE, "Error accepting connection", e);
                }
            }
        }
    }
    
    /**
     * Handles communication with one Executor (coordinator).
     */
    private class ClientHandler implements Runnable {
        private final Socket socket;
        
        public ClientHandler(Socket socket) {
            this.socket = socket;
        }
        
        @Override
        public void run() {
            String clientAddress = socket.getInetAddress().getHostAddress() + 
                                  ":" + socket.getPort();
            
            // Log du thread qui exécute (pour voir la réutilisation)
            LOGGER.info("Handling client " + clientAddress + 
                       " on thread: " + Thread.currentThread().getName());
            
            try (ObjectOutputStream out = new ObjectOutputStream(socket.getOutputStream());
                 ObjectInputStream in = new ObjectInputStream(socket.getInputStream())) {
                
                while (!socket.isClosed()) {
                    Object message = in.readObject();
                    LOGGER.info("Received message from " + clientAddress + ": " + message);
                    
                    if (message instanceof Messages.PrepareMessage) {
                        handlePrepare((Messages.PrepareMessage) message, out, clientAddress);
                    } else if (message instanceof Messages.DecisionMessage) {
                        handleDecision((Messages.DecisionMessage) message, out, clientAddress);
                    } else {
                        LOGGER.warning("Unknown message type: " + message.getClass());
                    }
                }
            } catch (EOFException e) {
                LOGGER.info("Client disconnected: " + clientAddress);
            } catch (Exception e) {
                LOGGER.log(Level.SEVERE, "Error handling client " + clientAddress, e);
            } finally {
                try {
                    socket.close();
                } catch (IOException e) {
                    LOGGER.log(Level.WARNING, "Error closing socket", e);
                }
            }
        }
        
        /**
         * Handles PREPARE phase: checks resources and locks them.
         */
        private void handlePrepare(Messages.PrepareMessage msg, 
                                  ObjectOutputStream out,
                                  String clientAddress) throws IOException {
            String txId = msg.getTransactionId();
            Map<String, Integer> resources = msg.getResourcesToLock();
            
            LOGGER.info("PREPARE phase for transaction " + txId + 
                       " from " + clientAddress + " - Resources: " + resources);
            
            boolean canPrepare = resourceManager.prepareResources(txId, resources);
            
            Messages.Vote vote = canPrepare ? Messages.Vote.YES : Messages.Vote.NO;
            String reason = canPrepare ? null : "Insufficient resources or locked";
            
            Messages.VoteMessage response = new Messages.VoteMessage(
                txId, vote, machineId, reason
            );
            
            out.writeObject(response);
            out.flush();
            
            LOGGER.info("Sent vote " + vote + " for transaction " + txId + 
                       " to " + clientAddress);
        }
        
        /**
         * Handles DECISION phase: commits or aborts the transaction.
         */
        private void handleDecision(Messages.DecisionMessage msg,
                                   ObjectOutputStream out,
                                   String clientAddress) throws IOException {
            String txId = msg.getTransactionId();
            Messages.Decision decision = msg.getDecision();
            
            LOGGER.info("DECISION phase for transaction " + txId + 
                       " from " + clientAddress + " - Decision: " + decision);
            
            if (decision == Messages.Decision.COMMIT) {
                resourceManager.commitTransaction(
                    txId,
                    msg.getToConsume(),
                    msg.getToProduce()
                );
                LOGGER.info("Transaction " + txId + " COMMITTED");
            } else {
                resourceManager.abortTransaction(txId);
                LOGGER.info("Transaction " + txId + " ABORTED");
            }
            
            // Send acknowledgment
            Messages.AckMessage ack = new Messages.AckMessage(txId, true);
            out.writeObject(ack);
            out.flush();
            
            LOGGER.info("Current inventory: " + resourceManager.getInventorySnapshot());
        }
    }
    
    /**
     * Arrête proprement la machine et le ThreadPool
     */
    public void stop() {
        running = false;
        
        LOGGER.info("Shutting down ThreadPool...");
        
        // 1. Empêche de nouvelles tâches d'être soumises
        threadPool.shutdown();
        
        try {
            // 2. Attend que les tâches en cours se terminent (max 10 secondes)
            if (!threadPool.awaitTermination(10, TimeUnit.SECONDS)) {
                // 3. Si timeout, force l'arrêt
                LOGGER.warning("ThreadPool did not terminate gracefully, forcing shutdown");
                threadPool.shutdownNow();
                
                // 4. Attend encore un peu
                if (!threadPool.awaitTermination(5, TimeUnit.SECONDS)) {
                    LOGGER.severe("ThreadPool did not terminate");
                }
            }
        } catch (InterruptedException e) {
            LOGGER.warning("Interrupted while waiting for ThreadPool termination");
            threadPool.shutdownNow();
            Thread.currentThread().interrupt();
        }
        
        // Fermer le ServerSocket
        try {
            if (serverSocket != null && !serverSocket.isClosed()) {
                serverSocket.close();
            }
        } catch (IOException e) {
            LOGGER.log(Level.WARNING, "Error closing server socket", e);
        }
        
        LOGGER.info("Machine stopped");
    }
    
    /**
     * Retourne des stats sur le ThreadPool (pour monitoring)
     */
    public String getThreadPoolStats() {
        if (threadPool instanceof ThreadPoolExecutor) {
            ThreadPoolExecutor tpe = (ThreadPoolExecutor) threadPool;
            return "ThreadPool Stats: " +
                   "Active=" + tpe.getActiveCount() + 
                   ", Pool=" + tpe.getPoolSize() +
                   ", Queue=" + tpe.getQueue().size() +
                   ", Completed=" + tpe.getCompletedTaskCount();
        }
        return "ThreadPool type does not support stats";
    }
    
    private static String getLocalAddress() {
        try {
            return InetAddress.getLocalHost().getHostAddress();
        } catch (UnknownHostException e) {
            return "localhost";
        }
    }
    
    /**
     * Main method to start a Machine from command line.
     * 
     * Usage: java Machine --resource "(A,3)" --resource "(B,5)" --port 12345 [--threads 10]
     */
    public static void main(String[] args) {
        // Configure logging
        try {
            LogManager.getLogManager().reset();
            
            // Console handler
            ConsoleHandler ch = new ConsoleHandler();
            ch.setLevel(Level.INFO);
            LOGGER.addHandler(ch);
            
            // File handler
            FileHandler fh = new FileHandler("machine_" + System.currentTimeMillis() + ".log", true);
            fh.setFormatter(new SimpleFormatter());
            fh.setLevel(Level.ALL);
            LOGGER.addHandler(fh);
            
            LOGGER.setLevel(Level.ALL);
        } catch (IOException e) {
            System.err.println("Failed to setup logger: " + e.getMessage());
        }
        
        // Parse arguments
        List<Resource> resources = new ArrayList<>();
        int port = 0;
        int threadPoolSize = 10; // Valeur par défaut
        
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--resource") && i + 1 < args.length) {
                try {
                    resources.add(Resource.parse(args[i + 1]));
                    i++;
                } catch (Exception e) {
                    LOGGER.severe("Invalid resource format: " + args[i + 1]);
                    System.exit(1);
                }
            } else if (args[i].equals("--port") && i + 1 < args.length) {
                try {
                    port = Integer.parseInt(args[i + 1]);
                    i++;
                } catch (NumberFormatException e) {
                    LOGGER.severe("Invalid port: " + args[i + 1]);
                    System.exit(1);
                }
            } else if (args[i].equals("--threads") && i + 1 < args.length) {
                try {
                    threadPoolSize = Integer.parseInt(args[i + 1]);
                    i++;
                } catch (NumberFormatException e) {
                    LOGGER.severe("Invalid thread pool size: " + args[i + 1]);
                    System.exit(1);
                }
            }
        }
        
        if (resources.isEmpty() || port == 0) {
            System.err.println("Usage: java Machine --resource \"(A,3)\" --resource \"(B,5)\" --port 12345 [--threads 10]");
            System.exit(1);
        }
        
        // Start machine with ThreadPool
        Machine machine = new Machine(port, resources, threadPoolSize);
        
        // Add shutdown hook
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            LOGGER.info("Shutting down machine...");
            LOGGER.info("Final " + machine.getThreadPoolStats());
            machine.stop();
        }));
        
        try {
            machine.start();
        } catch (IOException e) {
            LOGGER.log(Level.SEVERE, "Failed to start machine", e);
            System.exit(1);
        }
    }
}