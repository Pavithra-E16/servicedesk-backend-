-- The username is now the user's email address, so it must be as wide as users.email.
ALTER TABLE users ALTER COLUMN username NVARCHAR(200) NOT NULL;
