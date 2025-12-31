import java.io.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.logging.*;

/**
 * Test class - Launches multiple machines and executors using ProcessBuilder.
 * 
 * Design choices:
 * - Uses ProcessBuilder to launch separate JVM instances for machines and executors
 * - Configurable number of machines, executors, resources, reactions
 * - Manages process lifecycle (start, monitor, stop)
 * - Collects logs for analysis
 * 
 * Usage:
 * java Test --machines 2 --executors 2 --duration 30 --delay 1000 --seed 12345
 * 
 * Or with explicit configuration:
 * java Test --machine "(A,10),(B,10):12345" --machine "(C,10):12346" \
 *           --executor "A+B->2C" --executor "C->A" --delay 1000 --duration 30
 */
public class Test {
    private static final Logger LOGGER = Logger.getLogger(Test.class.getName());
    
    private final List<Process> processes = new ArrayList<>();
    private final List<String> machineAddresses = new ArrayList<>();
    private final int duration; // seconds
    
    public Test(int duration) {
        this.duration = duration;
        setupLogging();
    }
    
    private void setupLogging() {
        try {
            LogManager.getLogManager().reset();
            
            ConsoleHandler ch = new ConsoleHandler();
            ch.setLevel(Level.INFO);
            ch.setFormatter(new SimpleFormatter());
            LOGGER.addHandler(ch);
            
            FileHandler fh = new FileHandler("test_" + System.currentTimeMillis() + ".log", true);
            fh.setFormatter(new SimpleFormatter());
            fh.setLevel(Level.ALL);
            LOGGER.addHandler(fh);
            
            LOGGER.setLevel(Level.ALL);
        } catch (IOException e) {
            System.err.println("Failed to setup logger: " + e.getMessage());
        }
    }
    
    /**
     * Launches a Machine process.
     * @param resources List of resources like "(A,10),(B,5)"
     * @param port Port number for the machine
     */
    public void launchMachine(String resources, int port) throws IOException {
        LOGGER.info("Launching Machine on port " + port + " with resources: " + resources);
        
        ProcessBuilder pb = new ProcessBuilder(
            "java", "-cp", ".", "Machine",
            "--port", String.valueOf(port)
        );
        
        // Add resources
        String[] resourcePairs = resources.split(",(?=\\()"); // Split on comma before '('
        for (String res : resourcePairs) {
            pb.command().add("--resource");
            pb.command().add(res.trim());
        }
        
        // Redirect output to file
        File logFile = new File("machine_" + port + "_" + System.currentTimeMillis() + ".log");
        pb.redirectErrorStream(true);
        pb.redirectOutput(ProcessBuilder.Redirect.appendTo(logFile));
        
        Process p = pb.start();
        processes.add(p);
        machineAddresses.add("127.0.0.1:" + port);
        
        LOGGER.info("Machine started on port " + port + ", log: " + logFile.getName());
        
        // Wait a bit for machine to start
        try {
            Thread.sleep(1000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
    
    /**
     * Launches an Executor process.
     * @param reactions List of reactions like "A+B->2C"
     * @param delay Delay between reactions in milliseconds
     * @param seed Random seed for reproducibility
     */
    public void launchExecutor(List<String> reactions, long delay, long seed) throws IOException {
        LOGGER.info("Launching Executor with " + reactions.size() + " reactions, delay=" + delay + "ms, seed=" + seed);
        
        ProcessBuilder pb = new ProcessBuilder(
            "java", "-cp", ".", "Executor",
            "--delay", String.valueOf(delay),
            "--seed", String.valueOf(seed)
        );
        
        // Add reactions
        for (String reaction : reactions) {
            pb.command().add("--reaction");
            pb.command().add(reaction);
        }
        
        // Add machines
        for (String machine : machineAddresses) {
            pb.command().add("--machine");
            pb.command().add(machine);
        }
        
        // Redirect output to file
        File logFile = new File("executor_" + seed + "_" + System.currentTimeMillis() + ".log");
        pb.redirectErrorStream(true);
        pb.redirectOutput(ProcessBuilder.Redirect.appendTo(logFile));
        
        Process p = pb.start();
        processes.add(p);
        
        LOGGER.info("Executor started with seed " + seed + ", log: " + logFile.getName());
    }
    
    /**
     * Runs the test for the specified duration, then stops all processes.
     */
    public void run() {
        LOGGER.info("Test running for " + duration + " seconds...");
        
        try {
            Thread.sleep(duration * 1000L);
        } catch (InterruptedException e) {
            LOGGER.warning("Test interrupted");
        }
        
        LOGGER.info("Test duration reached, stopping all processes...");
        stopAll();
    }
    
    /**
     * Stops all running processes.
     */
    public void stopAll() {
        for (Process p : processes) {
            if (p.isAlive()) {
                p.destroy();
                try {
                    if (!p.waitFor(5, TimeUnit.SECONDS)) {
                        p.destroyForcibly();
                    }
                } catch (InterruptedException e) {
                    p.destroyForcibly();
                }
            }
        }
        LOGGER.info("All processes stopped");
    }
    
    /**
     * Main method with various configuration options.
     */
    public static void main(String[] args) {
        try {
            // Default configuration
            int numMachines = 2;
            int numExecutors = 2;
            int duration = 30; // seconds
            long delay = 1000; // milliseconds
            long baseSeed = System.currentTimeMillis();
            
            // Custom machine and executor configurations
            List<MachineConfig> machineConfigs = new ArrayList<>();
            List<ExecutorConfig> executorConfigs = new ArrayList<>();
            
            // Parse arguments
            for (int i = 0; i < args.length; i++) {
                switch (args[i]) {
                    case "--machines":
                        numMachines = Integer.parseInt(args[++i]);
                        break;
                    case "--executors":
                        numExecutors = Integer.parseInt(args[++i]);
                        break;
                    case "--duration":
                        duration = Integer.parseInt(args[++i]);
                        break;
                    case "--delay":
                        delay = Long.parseLong(args[++i]);
                        break;
                    case "--seed":
                        baseSeed = Long.parseLong(args[++i]);
                        break;
                    case "--machine":
                        // Format: "(A,10),(B,10):12345"
                        String[] parts = args[++i].split(":");
                        machineConfigs.add(new MachineConfig(parts[0], Integer.parseInt(parts[1])));
                        break;
                    case "--executor":
                        // Format: "A+B->2C"
                        if (executorConfigs.isEmpty()) {
                            executorConfigs.add(new ExecutorConfig());
                        }
                        executorConfigs.get(executorConfigs.size() - 1).reactions.add(args[++i]);
                        break;
                }
            }
            
            Test test = new Test(duration);
            
            // Launch machines
            if (machineConfigs.isEmpty()) {
                // Default configuration
                test.launchMachine("(A,10),(B,10)", 12345);
                test.launchMachine("(C,10)", 12346);
                if (numMachines > 2) {
                    for (int i = 2; i < numMachines; i++) {
                        test.launchMachine("(D," + (10 + i) + ")", 12345 + i);
                    }
                }
            } else {
                for (MachineConfig config : machineConfigs) {
                    test.launchMachine(config.resources, config.port);
                }
            }
            
            // Launch executors
            if (executorConfigs.isEmpty()) {
                // Default configuration
                List<String> reactions1 = Arrays.asList("A+B->2C", "C->A");
                List<String> reactions2 = Arrays.asList("A+B->2C");
                
                test.launchExecutor(reactions1, delay, baseSeed);
                test.launchExecutor(reactions2, delay, baseSeed + 1);
                
                for (int i = 2; i < numExecutors; i++) {
                    test.launchExecutor(reactions1, delay, baseSeed + i);
                }
            } else {
                for (int i = 0; i < executorConfigs.size(); i++) {
                    test.launchExecutor(executorConfigs.get(i).reactions, delay, baseSeed + i);
                }
            }
            
            // Add shutdown hook
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                System.out.println("\nShutdown signal received, stopping test...");
                test.stopAll();
            }));
            
            // Run test
            test.run();
            
        } catch (Exception e) {
            e.printStackTrace();
            System.exit(1);
        }
    }
    
    private static class MachineConfig {
        String resources;
        int port;
        
        MachineConfig(String resources, int port) {
            this.resources = resources;
            this.port = port;
        }
    }
    
    private static class ExecutorConfig {
        List<String> reactions = new ArrayList<>();
    }
}