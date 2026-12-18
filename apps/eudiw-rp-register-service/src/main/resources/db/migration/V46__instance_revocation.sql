ALTER TABLE relying_party_instance
    ADD COLUMN revoked_at DATE NULL,
    DROP COLUMN active;
