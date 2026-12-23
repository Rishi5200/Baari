-- The language a patient joined in, so alerts sent later (outside any web request) use it too.
-- Tokens from before this migration, and walk-ins added by reception, get English.
ALTER TABLE token
  ADD COLUMN language text NOT NULL DEFAULT 'EN' CHECK (language IN ('EN','HI'));
