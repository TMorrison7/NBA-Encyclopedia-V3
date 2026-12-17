-- Public, unique handle shown on profiles and comments.
-- The table's collation (utf8mb4_0900_ai_ci) is case-insensitive, so the unique index
-- also stops "KobeFan" and "kobefan" from both existing.

-- Existing rows need a value before the column can be NOT NULL: give them a placeholder
-- built from their id, which is already unique. Done in three steps so it works on a filled table.
ALTER TABLE user_account ADD COLUMN username VARCHAR(30) NULL AFTER id;

UPDATE user_account SET username = CONCAT('user_', LEFT(HEX(id), 24)) WHERE username IS NULL;

ALTER TABLE user_account
    MODIFY COLUMN username VARCHAR(30) NOT NULL,
    ADD CONSTRAINT uk_user_account_username UNIQUE (username);
