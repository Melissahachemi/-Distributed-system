import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Manages local resources on a machine with thread-safe operations.
 * 
 * Design choices:
 * - Uses ConcurrentHashMap for the resource inventory
 * - Individual locks per resource name to allow fine-grained concurrency
 * - Supports locking resources for 2PC transactions
 * - All operations are synchronized to prevent race conditions
 */
public class ResourceManager {
    private static final Logger LOGGER = Logger.getLogger(ResourceManager.class.getName());
    
    // Resource inventory: resource name -> quantity
    private final Map<String, Integer> inventory;
    
    // Locks for each resource: resource name -> lock
    private final Map<String, ReentrantLock> resourceLocks;
    
    // Track which resources are locked by which transaction
    private final Map<String, String> lockedBy; // resource name -> transaction ID
    
    private final Object managerLock = new Object();
    
    /**
     * Creates a new ResourceManager with initial resources.
     * @param initialResources List of initial resources
     */
    public ResourceManager(List<Resource> initialResources) {
        this.inventory = new ConcurrentHashMap<>();
        this.resourceLocks = new ConcurrentHashMap<>();
        this.lockedBy = new ConcurrentHashMap<>();
        
        for (Resource r : initialResources) {
            inventory.put(r.getName(), r.getQuantity());
            resourceLocks.put(r.getName(), new ReentrantLock());
            LOGGER.log(Level.INFO, "Initialized resource: {0}", r);
        }
    }
    
    /**
     * Checks if sufficient resources are available and locks them for a transaction.
     * This is used in the PREPARE phase of 2PC.
     * 
     * @param transactionId Unique transaction identifier
     * @param resources Map of resource names to required quantities
     * @return true if all resources can be locked, false otherwise
     */
    public boolean prepareResources(String transactionId, Map<String, Integer> resources) {
        synchronized (managerLock) {
            // First check: are all resources available?
            for (Map.Entry<String, Integer> entry : resources.entrySet()) {
                String name = entry.getKey();
                int required = entry.getValue();
                
                // Check if resource exists
                if (!inventory.containsKey(name)) {
                    LOGGER.log(Level.WARNING, "Transaction {0}: Resource {1} does not exist", new Object[]{transactionId, name});
                    return false;
                }
                
                // Check if already locked by another transaction
                if (lockedBy.containsKey(name) && !lockedBy.get(name).equals(transactionId)) {
                    LOGGER.log(Level.INFO, "Transaction {0}: Resource {1} is locked by {2}", new Object[]{transactionId, name, lockedBy.get(name)});
                    return false;
                }
                
                // Check if sufficient quantity available
                if (inventory.get(name) < required ) {
                    LOGGER.log(Level.INFO, "Transaction {0}: Insufficient {1} (need {2}, have {3})", new Object[]{transactionId, name, required, inventory.get(name)});
                    return false;
                }
            }
            
            // All checks passed: lock the resources
            for (String name : resources.keySet()) {
                lockedBy.put(name, transactionId);
                LOGGER.log(Level.INFO, "Transaction {0}: Locked resource {1}", new Object[]{transactionId, name});
            }
            
            return true;
        }
    }
    
    /**
     * Commits a transaction: consumes reactants and produces products.
     * This is called in the COMMIT phase of 2PC.
     * 
     * @param transactionId Unique transaction identifier
     * @param toConsume Resources to consume
     * @param toProduce Resources to produce
     */
    public void commitTransaction(String transactionId, 
                                Map<String, Integer> toConsume,
                                Map<String, Integer> toProduce) {
        synchronized (managerLock) {
            // Consume reactants
            for (Map.Entry<String, Integer> entry : toConsume.entrySet()) {
                String name = entry.getKey();
                int amount = entry.getValue();
                int current = inventory.get(name);
                inventory.put(name, current - amount);
                LOGGER.log(Level.INFO, "Transaction {0}: Consumed {1} of {2} (remaining: {3})", new Object[]{transactionId, amount, name, current - amount});
            }
            
            // Produce products
            for (Map.Entry<String, Integer> entry : toProduce.entrySet()) {
                String name = entry.getKey();
                int amount = entry.getValue();
                int current = inventory.getOrDefault(name, 0);
                
                // Initialize resource if it doesn't exist   !!!!!!!!!!!!!!!!!!!!!!!!!
                if (!inventory.containsKey(name)) {
                    resourceLocks.put(name, new ReentrantLock());
                }
                
                inventory.put(name, current + amount);
                LOGGER.log(Level.INFO, "Transaction {0}: Produced {1} of {2} (total: {3}{4})", new Object[]{transactionId, amount, name, current, amount});
            }
            
            // Release locks
            releaseLocks(transactionId);
        }
    }
    
    /**
     * Aborts a transaction and releases all locks.
     * This is called in the ABORT phase of 2PC.
     * 
     * @param transactionId Unique transaction identifier
     */
    public void abortTransaction(String transactionId) {
        synchronized (managerLock) {
            LOGGER.log(Level.INFO, "Transaction {0}: ABORTED", transactionId);
            releaseLocks(transactionId);
        }
    }
    
    private void releaseLocks(String transactionId) {
        List<String> toRelease = new ArrayList<>();
        for (Map.Entry<String, String> entry : lockedBy.entrySet()) {
            if (entry.getValue().equals(transactionId)) {
                toRelease.add(entry.getKey());
            }
        }
        
        for (String name : toRelease) {
            lockedBy.remove(name);
            LOGGER.log(Level.INFO, "Transaction {0}: Released lock on {1}", new Object[]{transactionId, name});
        }
    }
    
    /**
     * Gets a snapshot of current inventory.
     */
    public Map<String, Integer> getInventorySnapshot() {
        synchronized (managerLock) {
            return new HashMap<>(inventory);
        }
    }
    
    @Override
    public String toString() {
        synchronized (managerLock) {
            return "ResourceManager{inventory=" + inventory + "}";
        }
    }
}