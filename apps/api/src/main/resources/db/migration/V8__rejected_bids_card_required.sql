-- GPW-66: a bid without a verified card is rejected, and its record says so. The previous version of the API
-- keeps working on this table, because it only writes the other reasons.
ALTER TABLE rejected_bids DROP CONSTRAINT rejected_bids_reason_check;
ALTER TABLE rejected_bids ADD CONSTRAINT rejected_bids_reason_check
    CHECK (reason IN ('AUCTION_CLOSED', 'SELLER_CANNOT_BID', 'BID_TOO_LOW', 'PAYMENT_PENDING', 'CARD_REQUIRED'));
