import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.*;

/**
 * Executor class - Acts as the coordinator in the 2PC protocol.
 * * Design choices:
 * - Executes reactions in an infinite loop with configurable delay
 * - Implements the Two-Phase Commit protocol as coordinator
 * - Maintains connections to multiple machines
 * - Tracks statistics: total transactions, committed, aborted
 * - Uses UUID for unique transaction IDs
 * * 2PC Protocol implementation:
 * Phase 1 (PREPARE): Send prepare message to all participants, collect votes
 * Phase 2 (DECISION): If all YES -> COMMIT, else ABORT
 * * Usage:
 * java Executor --reaction "2A + 3C -> 2B" --machine "127.0.0.1:12345" --delay 1000 --seed 12345
 */
public class Executor {
    private static final Logger LOGGER = Logger.getLogger(Executor.class.getName());
    
    private final List<Reaction> reactions;
    private final Map<String, MachineConnection> machines; // machineId -> connection
    private final Random random;
    private final long delayMs;
    
    // Statistics
    private final AtomicInteger totalTransactions = new AtomicInteger(0);
    private final AtomicInteger committedTransactions = new AtomicInteger(0);
    private final AtomicInteger abortedTransactions = new AtomicInteger(0);
    
    private volatile boolean running = true;
    
    public Executor(List<Reaction> reactions, List<String> machineAddresses, long delayMs, long seed) {
    // ----------------------------------------------------
        this.reactions = reactions;
        this.machines = new HashMap<>();
        this.random = new Random(seed); // 
        this.delayMs = delayMs;
        
        // Connect to all machines
        for (String address : machineAddresses) {
            try {
                MachineConnection conn = new MachineConnection(address);
                machines.put(address, conn);
                LOGGER.info("Connected to machine: " + address);
            } catch (IOException e) {
                LOGGER.log(Level.SEVERE, "Failed to connect to machine " + address, e);
            }
        }
        
        LOGGER.log(Level.INFO, "Executor initialized with {0} reactions and {1} machines (Seed: {2})", 
                new Object[]{reactions.size(), machines.size(), seed});
    }
    
    /**
     * Main execution loop: randomly selects and executes reactions.
     */
    public void run() {
        LOGGER.info("Executor started");
        
        while (running) {
            try {
                // Select random reaction
                Reaction reaction = reactions.get(random.nextInt(reactions.size()));
                
                // Execute with 2PC
                executeReaction(reaction);
                
                // Wait before next reaction
                if (delayMs > 0) {
                    Thread.sleep(delayMs);
                    
                }
                LOGGER.info("Executor stopped. Statistics: Total=" + totalTransactions.get() +
                ", Committed=" + committedTransactions.get() +
                ", Aborted=" + abortedTransactions.get() +
                ", Ratio=" + getCommitRatio());
                
            } catch (InterruptedException e) {
                LOGGER.info("Executor interrupted");
                break;
            } catch (Exception e) {
                LOGGER.log(Level.SEVERE, "Error executing reaction", e);
            }
        }
        // Le log des statistiques est crucial pour le script benchmark.py
        LOGGER.info("Executor stopped. Statistics: Total=" + totalTransactions.get() +
                ", Committed=" + committedTransactions.get() +
                ", Aborted=" + abortedTransactions.get() +
                ", Ratio=" + getCommitRatio());
    }
    
    /**
     * Executes a reaction using the Two-Phase Commit protocol.
     */
    private void executeReaction(Reaction reaction) {
        String txId = UUID.randomUUID().toString().substring(0, 8);
        totalTransactions.incrementAndGet();
        
        LOGGER.info("=== Starting transaction " + txId + " for reaction: " + reaction + " ===");
        
        // Ce Map va retenir quelle machine a accepté de donner quelle ressource
        // Structure : MachineID -> {Ressource -> Quantité}
        Map<String, Map<String, Integer>> successfulLocks = new HashMap<>();
        
        // Liste des ingrédients qu'il nous faut trouver (ex: {A=1, B=1})
        Map<String, Integer> remainingIngredients = reaction.getReactants();
        
        boolean failure = false;

        // ---------------------------------------------------------
        // PHASE 1 : RECHERCHE ET VERROUILLAGE (Discovery & Lock)
        // ---------------------------------------------------------
        LOGGER.info("Transaction " + txId + " - PHASE 1: DISCOVERY & PREPARE");

        // Pour chaque ingrédient nécessaire (ex: A, puis B)
        for (Map.Entry<String, Integer> ingredient : remainingIngredients.entrySet()) {
            String resName = ingredient.getKey();
            int qtyNeeded = ingredient.getValue();
            boolean found = false;
            
            // On mélange la liste des machines pour ne pas toujours demander à la même en premier
            // Utilisation du 'random' initialisé par la seed
            List<String> machineIds = new ArrayList<>(machines.keySet());
            Collections.shuffle(machineIds, random); // <-- Utilisation du générateur aléatoire seedé

            // On cherche une machine qui possède cette ressource
            for (String machineId : machineIds) {
                MachineConnection conn = machines.get(machineId);
                
                try {
                    // On prépare une demande juste pour CETTE ressource
                    Map<String, Integer> askFor = new HashMap<>();
                    askFor.put(resName, qtyNeeded);
                    
                    Messages.PrepareMessage prepareMsg = new Messages.PrepareMessage(
                        txId, askFor, reaction
                    );
                    
                    // On demande !
                    LOGGER.info("Searching " + resName + " on " + machineId + "...");
                    Messages.VoteMessage vote = conn.sendPrepare(prepareMsg);
                    
                    if (vote.getVote() == Messages.Vote.YES) {
                        LOGGER.info("FOUND " + resName + " on " + machineId);
                        
                        // On note que cette machine participe
                        successfulLocks.putIfAbsent(machineId, new HashMap<>());
                        successfulLocks.get(machineId).put(resName, qtyNeeded);
                        
                        found = true;
                        break; // Super, on a trouvé cet ingrédient, on passe au suivant !
                    }
                    
                } catch (Exception e) {
                    LOGGER.warning("Failed to contact " + machineId);
                }
            }
            
            if (!found) {
                LOGGER.warning("FAILED to find resource: " + resName + " on any machine.");
                failure = true;
                break; // Impossible de continuer si un ingrédient manque
            }
        }

        // ---------------------------------------------------------
        // PHASE 2 : DÉCISION (Commit ou Abort)
        // ---------------------------------------------------------
        if (!failure) {
            // Tout est trouvé ! On valide partout.
            commitTransaction(txId, reaction, successfulLocks);
        } else {
            // Il manque quelque chose, on annule tout ce qu'on a déjà verrouillé
            LOGGER.info("Transaction " + txId + " - Missing resources, aborting...");
            abortTransaction(txId, successfulLocks);

        }
        LOGGER.info("Transaction commited  " + committedTransactions.toString());
                LOGGER.info("Transaction totale  " + totalTransactions.toString());


    }
    
    /**
     * Commits the transaction on all participating machines.
     */

private void commitTransaction(String txId, Reaction reaction, 
                            Map<String, Map<String, Integer>> machineResources) {
    LOGGER.info("Transaction " + txId + " - Sending COMMIT decision");
    
    // Choisir la première machine comme productrice
    String producerMachine = machineResources.keySet().iterator().next();
    LOGGER.info("Producer machine: " + producerMachine); 

    for (Map.Entry<String, Map<String, Integer>> entry : machineResources.entrySet()) {
        String machineId = entry.getKey();
        Map<String, Integer> resources = entry.getValue();
        
        MachineConnection conn = machines.get(machineId);
        if (conn == null) continue;
        
        try {
            // 1. Consommer les réactifs (seulement ceux verrouillés sur cette machine)
            Map<String, Integer> toConsume = new HashMap<>();
            for (String resName : resources.keySet()) {
                // Utiliser la quantité totale requise pour la réaction (même si la machine n'en détient qu'une partie,
                // dans ce modèle, chaque machine est verrouillée pour la quantité totale nécessaire si elle vote OUI)
                // C'est potentiellement un point faible du 2PC si les ressources étaient distribuées sans coordination de quantité.
                // En se basant sur la logique de prepareResources dans ResourceManager, chaque machine prépare *la totalité*
                // de la quantité requise si elle la possède.
                if (reaction.getReactants().containsKey(resName)) {
                    toConsume.put(resName, reaction.getReactants().get(resName));
                }
            }
            
            // 2. Produire UNIQUEMENT sur la machine productrice
            Map<String, Integer> toProduce;
            if (machineId.equals(producerMachine)) {
                toProduce = new HashMap<>(reaction.getProducts());
                LOGGER.info("Machine " + machineId + " will produce: " + toProduce);
            } else {
                toProduce = new HashMap<>();  // Les autres ne produisent rien
            }

            Messages.DecisionMessage decision = new Messages.DecisionMessage(
                txId, Messages.Decision.COMMIT, toConsume, toProduce
            );
            
            conn.sendDecision(decision);
            LOGGER.info("Sent COMMIT to " + machineId + 
                    " (consume: " + toConsume + ", produce: " + toProduce + ")");
            
        } catch (IOException | ClassNotFoundException e) {
            LOGGER.log(Level.SEVERE, "Error sending COMMIT to " + machineId, e);
        }
    }
    
    committedTransactions.incrementAndGet();
    LOGGER.info("=== Transaction " + txId + " COMMITTED ===");
}
    /**
     * Aborts the transaction on all participating machines.
     */
private void abortTransaction(String txId, Map<String, Map<String, Integer>> machineResources) {        LOGGER.info("Transaction " + txId + " - Sending ABORT decision");
        
        for (String machineId : machineResources.keySet()) {
            MachineConnection conn = machines.get(machineId);
            if (conn == null) continue;
            
            try {
                Messages.DecisionMessage decision = new Messages.DecisionMessage(
                    txId, Messages.Decision.ABORT, new HashMap<>(), new HashMap<>()
                );
                
                conn.sendDecision(decision);
                LOGGER.info("Sent ABORT to " + machineId);
                
            } catch (IOException | ClassNotFoundException e) {
                LOGGER.log(Level.SEVERE, "Error sending ABORT to " + machineId, e);
            }
        }
        
        abortedTransactions.incrementAndGet();
        LOGGER.info("=== Transaction " + txId + " ABORTED ===");
    }
    
    public double getCommitRatio() {
        int total = totalTransactions.get();
        return total == 0 ? 0.0 : (1.0* committedTransactions.get()) / (1.0*total);
    }
    
    public void stop() {
        running = false;
        for (MachineConnection conn : machines.values()) {
            conn.close();
        }
    }
    
    /**
     * Manages connection to a single machine.
     */
    private static class MachineConnection {
        private final Socket socket;
        private final ObjectOutputStream out;
        private final ObjectInputStream in;
        private final String address;
        
        public MachineConnection(String address) throws IOException {
            this.address = address;
            String[] parts = address.split(":");
            String host = parts[0];
            int port = Integer.parseInt(parts[1]);
            
            this.socket = new Socket(host, port);
            this.out = new ObjectOutputStream(socket.getOutputStream());
            this.in = new ObjectInputStream(socket.getInputStream());
        }
        
        public Messages.VoteMessage sendPrepare(Messages.PrepareMessage msg) 
                throws IOException, ClassNotFoundException {
            out.writeObject(msg);
            out.flush();
            return (Messages.VoteMessage) in.readObject();
        }
        
        public Messages.AckMessage sendDecision(Messages.DecisionMessage msg)
                throws IOException, ClassNotFoundException {
            out.writeObject(msg);
            out.flush();
            return (Messages.AckMessage) in.readObject();
        }
        
        public void close() {
            try {
                socket.close();
            } catch (IOException e) {
                // Ignore
            }
        }
    }
    
    /**
     * Main method to start an Executor from command line.
     * * Usage: java Executor --reaction "2A + 3C -> 2B" --machine "127.0.0.1:12345" --delay 1000 --seed 12345
     */
    public static void main(String[] args) {
        // Configure logging
        try {
            LogManager.getLogManager().reset();
            
            ConsoleHandler ch = new ConsoleHandler();
            ch.setLevel(Level.INFO);
            LOGGER.addHandler(ch);
            
            // Utilisation d'un nom de log dynamique, basé sur la SEED si disponible, sinon le temps.
            String logFileName = "executor_temp.log"; 
            
            // --- NOUVEAU : Tentative de déterminer la seed à l'avance pour le nom de fichier ---
            long initialSeed = 0;
            for (int i = 0; i < args.length; i++) {
                if (args[i].equals("--seed") && i + 1 < args.length) {
                    try {
                        initialSeed = Long.parseLong(args[i + 1]);
                        logFileName = "executor_" + initialSeed + "_" + System.currentTimeMillis() + ".log";
                        break;
                    } catch (NumberFormatException e) {
                        // ignore, will use default log name
                    }
                }
            }
            if (initialSeed == 0) {
                logFileName = "executor_" + System.currentTimeMillis() + ".log";
            }
            // ----------------------------------------------------------------------------------
            
            FileHandler fh = new FileHandler(logFileName, true);
            fh.setFormatter(new SimpleFormatter());
            fh.setLevel(Level.ALL);
            LOGGER.addHandler(fh);
            
            LOGGER.setLevel(Level.ALL);
        } catch (IOException e) {
            System.err.println("Failed to setup logger: " + e.getMessage());
        }
        
        // Parse arguments
        List<Reaction> reactions = new ArrayList<>();
        List<String> machines = new ArrayList<>();
        long delay = 1000; // Default 1 second
        long seed = System.currentTimeMillis(); // <-- NOUVEAU : Seed par défaut
        
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--reaction") && i + 1 < args.length) {
                try {
                    reactions.add(Reaction.parse(args[i + 1]));
                    i++;
                } catch (Exception e) {
                    LOGGER.severe("Invalid reaction format: " + args[i + 1]);
                    System.exit(1);
                }
            } else if (args[i].equals("--machine") && i + 1 < args.length) {
                machines.add(args[i + 1]);
                i++;
            } else if (args[i].equals("--delay") && i + 1 < args.length) {
                try {
                    delay = Long.parseLong(args[i + 1]);
                    i++;
                } catch (NumberFormatException e) {
                    LOGGER.severe("Invalid delay: " + args[i + 1]);
                    System.exit(1);
                }
            // --- MODIFICATION ICI : Lecture de l'argument --seed ---
            } else if (args[i].equals("--seed") && i + 1 < args.length) { 
                try {
                    seed = Long.parseLong(args[i + 1]);
                    i++;
                } catch (NumberFormatException e) {
                    LOGGER.severe("Invalid seed: " + args[i + 1]);
                    System.exit(1);
                }
            // -------------------------------------------------------
            }
        }
        
        if (reactions.isEmpty() || machines.isEmpty()) {
            System.err.println("Usage: java Executor --reaction \"2A + 3C -> 2B\" " +
                            "--machine \"127.0.0.1:12345\" --delay 1000 --seed 12345");
            System.exit(1);
        }
        
        // Start executor
        Executor executor = new Executor(reactions, machines, delay, seed); // <-- PASSAGE DE LA SEED
        
        // Add shutdown hook
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            LOGGER.info("Shutting down executor...");
            executor.stop();
        }));
        
        executor.run();
        
    }
}