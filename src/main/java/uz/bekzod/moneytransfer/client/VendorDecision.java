package uz.bekzod.moneytransfer.client;

public enum VendorDecision {
    APPROVED,
    DECLINED,
    /** The vendor refused to process the request, a retry would get the same answer. */
    INVALID_REQUEST,
    /** No clear answer. The vendor may have approved the payment, so ask again later. */
    UNKNOWN
}
