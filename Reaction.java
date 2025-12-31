import java.io.Serializable;
import java.util.*;

/**
 * Represents a reaction rule: reactants -> products
 * Example: "2A + 3C -> 2B" means consuming 2 units of A and 3 of C to produce 2 of B
 * 
 * Design choice: Reactions are immutable and thread-safe.
 * The parsing logic supports the format "nA + mB -> kC + lD"
 */
public class Reaction implements Serializable {
    private static final long serialVersionUID = 1L;
    
    private final Map<String, Integer> reactants; // Resources consumed
    private final Map<String, Integer> products;  // Resources produced
    private final String originalString;
    
    /**
     * Creates a new reaction.
     * @param reactants Map of resource names to quantities consumed
     * @param products Map of resource names to quantities produced
     */
    public Reaction(Map<String, Integer> reactants, Map<String, Integer> products) {
        this.reactants = new HashMap<>(reactants);
        this.products = new HashMap<>(products);
        this.originalString = buildString();
    }
    
    /**
     * Parses a reaction from string format "2A + 3C -> 2B"
     * @param str The string representation
     * @return The parsed Reaction
     */
    public static Reaction parse(String str) {
        String[] parts = str.split("->");
        if (parts.length != 2) {
            throw new IllegalArgumentException("Invalid reaction format: " + str);
        }
        
        Map<String, Integer> reactants = parseResourceList(parts[0].trim());
        Map<String, Integer> products = parseResourceList(parts[1].trim());
        
        return new Reaction(reactants, products);
    }
    
    private static Map<String, Integer> parseResourceList(String str) {
        Map<String, Integer> result = new HashMap<>();
        if (str.isEmpty()) return result;
        
        String[] items = str.split("\\+");
        for (String item : items) {
            item = item.trim();
            
            // Parse coefficient and resource name
            int quantity = 1;
            String name;
            
            // Check if starts with a number
            int i = 0;
            while (i < item.length() && Character.isDigit(item.charAt(i))) {
                i++;
            }
            
            if (i > 0) {
                quantity = Integer.parseInt(item.substring(0, i));
                name = item.substring(i).trim();
            } else {
                name = item;
            }
            
            result.put(name, result.getOrDefault(name, 0) + quantity);
        }
        return result;
    }
    public Map<String, Integer> getReactants() {
        return new HashMap<>(reactants);
    }
    public Map<String, Integer> getProducts() {
        return new HashMap<>(products);
    }
    /**
     * Gets all resource names involved in this reaction.
     */
    public Set<String> getAllResourceNames() {
        Set<String> all = new HashSet<>();
        all.addAll(reactants.keySet());
        all.addAll(products.keySet());
        return all;
    }
    
    private String buildString() {
        StringBuilder sb = new StringBuilder();
        
        boolean first = true;
        for (Map.Entry<String, Integer> e : reactants.entrySet()) {
            if (!first) sb.append(" + ");
            if (e.getValue() > 1) sb.append(e.getValue());
            sb.append(e.getKey());
            first = false;
        }
        
        sb.append(" -> ");
        
        first = true;
        for (Map.Entry<String, Integer> e : products.entrySet()) {
            if (!first) sb.append(" + ");
            if (e.getValue() > 1) sb.append(e.getValue());
            sb.append(e.getKey());
            first = false;
        }
        
        return sb.toString();
    }
    
    @Override
    public String toString() {
        return originalString;
    }
}