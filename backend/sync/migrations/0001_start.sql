-- Everything a person saves is in records.body, locked on their device. The key never comes here.
CREATE TABLE vaults (
  id TEXT PRIMARY KEY,
  owner TEXT NOT NULL,               -- the Nuvio account's ID, scrambled with a secret only the Worker has
  current INTEGER NOT NULL,          -- 0: replaced by Start Over, erased at erase_at unless one of its devices keeps it
  erase_at INTEGER,
  epoch INTEGER NOT NULL,            -- which key the records are locked with; grows when a device is removed
  change INTEGER NOT NULL,           -- grows with every save
  rotation TEXT,                     -- the last key change's own mark, so its steps happen together or not at all
  key_check TEXT NOT NULL,           -- hash of a proof made from the key
  code_check TEXT,                   -- hash of a proof made from the recovery code
  wrapped_key TEXT                   -- the key, locked with the recovery code
);
CREATE UNIQUE INDEX one_current_vault ON vaults(owner) WHERE current = 1;
CREATE INDEX vaults_to_erase ON vaults(erase_at) WHERE erase_at IS NOT NULL;

CREATE TABLE devices (
  id TEXT PRIMARY KEY,
  vault TEXT NOT NULL,
  sign_key TEXT NOT NULL,            -- its public key, which its requests are checked with
  joined INTEGER NOT NULL,           -- 0: waiting to be approved
  expires_at INTEGER,                -- when a waiting device is forgotten
  seen_day INTEGER,
  hello TEXT, reply TEXT, reveal TEXT, -- the approval's messages, passed on as they are
  sealed TEXT,                       -- the key, locked so only this device can open it
  sealed_epoch INTEGER
);
CREATE INDEX devices_of_vault ON devices(vault);
CREATE INDEX devices_waiting ON devices(expires_at) WHERE expires_at IS NOT NULL;

CREATE TABLE records (
  vault TEXT NOT NULL,
  name TEXT NOT NULL,
  version INTEGER NOT NULL,
  epoch INTEGER NOT NULL,
  body TEXT NOT NULL,
  PRIMARY KEY (vault, name)
) WITHOUT ROWID;
