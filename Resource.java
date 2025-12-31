import java.io.Serializable;
import java.util.Objects;

/**
 * Represents a resource with a name and quantity.
 * This class is immutable and thread-safe.
 * Used to represent resources in the distributed system.
 */
public class Resource implements Serializable {
    private static final long serialVersionUID = 1L;
    
    private final String name;
    private final int quantity;
    
    /**
     * Creates a new resource.
     * @param name The name of the resource (e.g., "A", "B", "C")
     * @param quantity The quantity of the resource (must be >= 0)
     * @throws IllegalArgumentException if quantity is negative
     */
    public Resource(String name, int quantity) {
        if (quantity < 0) {
            throw new IllegalArgumentException("Quantity cannot be negative");
        }
        this.name = Objects.requireNonNull(name, "Name cannot be null");
        this.quantity = quantity;
    }
    
    public String getName() {
        return name;
    }
    
    public int getQuantity() {
        return quantity;
    }
    
    /**
     * Creates a new Resource with updated quantity.
     * @param newQuantity The new quantity
     * @return A new Resource instance
     */
    public Resource withQuantity(int newQuantity) {
        return new Resource(name, newQuantity);
    }
    
    /**
     * Parses a resource from string format "(A,3)"
     * @param str The string representation
     * @return The parsed Resource
     */
    public static Resource parse(String str) {
        str = str.trim().replaceAll("[()]", "");
        String[] parts = str.split(",");
        if (parts.length != 2) {
            throw new IllegalArgumentException("Invalid resource format: " + str);
        }
        return new Resource(parts[0].trim(), Integer.parseInt(parts[1].trim()));
    }
    
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        Resource resource = (Resource) o;
        return quantity == resource.quantity && name.equals(resource.name);
    }
    
    @Override
    public int hashCode() {
        return Objects.hash(name, quantity);
    }
    
    @Override
    public String toString() {
        return "(" + name + "," + quantity + ")";
    }
}