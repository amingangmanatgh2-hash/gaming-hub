-- Vault reset (forgotten second password): contact info sealed to the old key is moved here
-- instead of being deleted, together with the old wrapped key in settings 'vault_old'. If the old
-- second password is ever remembered it can still be opened. Additive only.
ALTER TABLE players ADD COLUMN pii_old TEXT;
