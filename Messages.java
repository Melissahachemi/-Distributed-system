import java.io.Serializable;
import java.util.Map;

/**
 * Messages used in the Two-Phase Commit protocol.
 * 
 * Protocol flow:
 * 1. Coordinator -> Participants: PrepareMessage
 * 2. Participants -> Coordinator: VoteMessage (YES/NO)
 * 3. Coordinator -> Participants: DecisionMessage (COMMIT/ABORT)
 * 
 * All messages are serializable for network transmission.
 */
public class Messages {
    
    public enum MessageType {
        PREPARE,
        VOTE,
        DECISION
    }
    
    public enum Vote {
        YES,
        NO
    }
    
    public enum Decision {
        COMMIT,
        ABORT
    }
    
    /**
     * Base message class containing common fields.
     */
    public static abstract class Message implements Serializable {
        private static final long serialVersionUID = 1L;
        protected final String transactionId;
        protected final MessageType type;
        
        public Message(String transactionId, MessageType type) {
            this.transactionId = transactionId;
            this.type = type;
        }
        
        public String getTransactionId() {
            return transactionId;
        }
        
        public MessageType getType() {
            return type;
        }
    }
    
    /**
     * PREPARE message sent by coordinator to participants.
     * Contains the resources that need to be locked.
     */
    public static class PrepareMessage extends Message {
        private static final long serialVersionUID = 1L;
        private final Map<String, Integer> resourcesToLock;
        private final Reaction reaction;
        
        public PrepareMessage(String transactionId, Map<String, Integer> resourcesToLock, Reaction reaction) {
            super(transactionId, MessageType.PREPARE);
            this.resourcesToLock = resourcesToLock;
            this.reaction = reaction;
        }
        
        public Map<String, Integer> getResourcesToLock() {
            return resourcesToLock;
        }
        
        public Reaction getReaction() {
            return reaction;
        }
        
        @Override
        public String toString() {
            return "PrepareMessage{txId=" + transactionId + 
                ", resources=" + resourcesToLock + "}";
        }
    }
    
    /**
     * VOTE message sent by participant to coordinator.
     * Contains YES if ready to commit, NO otherwise.
     */
    public static class VoteMessage extends Message {
        private static final long serialVersionUID = 1L;
        private final Vote vote;
        private final String machineId;
        private final String reason; // reason for NO vote
        
        public VoteMessage(String transactionId, Vote vote, String machineId, String reason) {
            super(transactionId, MessageType.VOTE);
            this.vote = vote;
            this.machineId = machineId;
            this.reason = reason;
        }
        
        public VoteMessage(String transactionId, Vote vote, String machineId) {
            this(transactionId, vote, machineId, null);
        }
        
        public Vote getVote() {
            return vote;
        }
        
        public String getMachineId() {
            return machineId;
        }
        
        public String getReason() {
            return reason;
        }
        
        @Override
        public String toString() {
            String str = "VoteMessage{txId=" + transactionId + 
                        ", vote=" + vote + 
                        ", from=" + machineId;
            if (reason != null) {
                str += ", reason=" + reason;
            }
            return str + "}";
        }
    }
    
    /**
     * DECISION message sent by coordinator to participants.
     * Contains COMMIT or ABORT decision.
     */
    public static class DecisionMessage extends Message {
        private static final long serialVersionUID = 1L;
        private final Decision decision;
        private final Map<String, Integer> toConsume;
        private final Map<String, Integer> toProduce;
        
        public DecisionMessage(String transactionId, Decision decision,
                            Map<String, Integer> toConsume,
                            Map<String, Integer> toProduce) {
            super(transactionId, MessageType.DECISION);
            this.decision = decision;
            this.toConsume = toConsume;
            this.toProduce = toProduce;
        }
        
        public Decision getDecision() {
            return decision;
        }
        
        public Map<String, Integer> getToConsume() {
            return toConsume;
        }
        
        public Map<String, Integer> getToProduce() {
            return toProduce;
        }
        
        @Override
        public String toString() {
            return "DecisionMessage{txId=" + transactionId + 
                ", decision=" + decision + "}";
        }
    }
    
    /**
     * Response to any message (for acknowledgment).
     */
    public static class AckMessage implements Serializable {
        private static final long serialVersionUID = 1L;
        private final String transactionId;
        private final boolean success;
        
        public AckMessage(String transactionId, boolean success) {
            this.transactionId = transactionId;
            this.success = success;
        }
        
        public String getTransactionId() {
            return transactionId;
        }
        
        public boolean isSuccess() {
            return success;
        }
        
        @Override
        public String toString() {
            return "AckMessage{txId=" + transactionId + ", success=" + success + "}";
        }
    }
}