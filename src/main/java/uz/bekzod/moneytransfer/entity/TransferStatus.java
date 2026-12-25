package uz.bekzod.moneytransfer.entity;

public enum TransferStatus {
    /** The amount is taken from the sender, the vendor has not decided yet. */
    PENDING,
    /** The vendor approved, the receiver has the money. */
    COMPLETED,
    /** The vendor declined, the sender got the money back. */
    REJECTED
}
