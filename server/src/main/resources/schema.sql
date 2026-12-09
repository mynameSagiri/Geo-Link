CREATE TABLE IF NOT EXISTS members (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  login varchar(32) UNIQUE NOT NULL,
  password_hash text NOT NULL
);
CREATE TABLE IF NOT EXISTS sessions (
  token_hash char(64) PRIMARY KEY,
  member_id bigint NOT NULL REFERENCES members(id) ON DELETE CASCADE,
  expires_at timestamptz NOT NULL
);
CREATE TABLE IF NOT EXISTS friendships (
  low_id bigint NOT NULL REFERENCES members(id),
  high_id bigint NOT NULL REFERENCES members(id),
  inviter bigint NOT NULL REFERENCES members(id),
  accepted boolean NOT NULL DEFAULT false,
  PRIMARY KEY(low_id, high_id),
  CHECK (low_id < high_id AND inviter IN (low_id, high_id))
);
CREATE TABLE IF NOT EXISTS places (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  owner_id bigint NOT NULL REFERENCES members(id),
  title varchar(100) NOT NULL,
  description varchar(2000) NOT NULL,
  lat double precision NOT NULL CHECK (lat BETWEEN -90 AND 90),
  lon double precision NOT NULL CHECK (lon BETWEEN -180 AND 180),
  photo bytea,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS places_owner ON places(owner_id,id);
CREATE TABLE IF NOT EXISTS deliveries (
  place_id bigint NOT NULL REFERENCES places(id),
  recipient bigint NOT NULL REFERENCES members(id),
  sent_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY(place_id,recipient)
);
CREATE INDEX IF NOT EXISTS deliveries_recipient ON deliveries(recipient,sent_at);
ALTER TABLE places ADD COLUMN IF NOT EXISTS published boolean NOT NULL DEFAULT false;
ALTER TABLE places ADD COLUMN IF NOT EXISTS thumbnail bytea;
CREATE TABLE IF NOT EXISTS place_comments (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    place_id bigint NOT NULL REFERENCES places(id) ON DELETE CASCADE,
    author_id bigint NOT NULL REFERENCES members(id) ON DELETE CASCADE,
    body varchar(300) NOT NULL CHECK (length(trim(body)) > 0)
);
CREATE INDEX IF NOT EXISTS place_comments_thread ON place_comments(place_id,id);
ALTER TABLE members ADD COLUMN IF NOT EXISTS bio varchar(1000) NOT NULL DEFAULT '';
ALTER TABLE members ADD COLUMN IF NOT EXISTS avatar bytea;
CREATE TABLE IF NOT EXISTS profile_photos (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    member_id bigint NOT NULL REFERENCES members(id) ON DELETE CASCADE,
    photo bytea NOT NULL,
    thumbnail bytea NOT NULL
);
CREATE INDEX IF NOT EXISTS profile_photos_member ON profile_photos(member_id,id);
CREATE TABLE IF NOT EXISTS place_images (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    place_id bigint NOT NULL REFERENCES places(id) ON DELETE CASCADE,
    photo bytea NOT NULL,
    thumbnail bytea NOT NULL
);
CREATE INDEX IF NOT EXISTS place_images_gallery ON place_images(place_id,id);
CREATE TABLE IF NOT EXISTS meme_rooms (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    host bigint NOT NULL REFERENCES members(id),
    phase text NOT NULL DEFAULT 'lobby',
    game_no integer NOT NULL DEFAULT 1,
    round_no integer NOT NULL DEFAULT 1,
    current_entry bigint,
    reveal_until timestamptz
);
CREATE TABLE IF NOT EXISTS meme_seats (
    room bigint REFERENCES meme_rooms(id) ON DELETE CASCADE,
    player bigint REFERENCES members(id),
    status text NOT NULL CHECK (status IN ('invited','joined','left')),
    PRIMARY KEY(room,player)
);
CREATE UNIQUE INDEX IF NOT EXISTS meme_active_player ON meme_seats(player) WHERE status='joined';
CREATE TABLE IF NOT EXISTS meme_entries (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    room bigint NOT NULL REFERENCES meme_rooms(id) ON DELETE CASCADE,
    round_no integer NOT NULL,
    author bigint NOT NULL REFERENCES members(id),
    lat double precision NOT NULL, lon double precision NOT NULL,
    caption varchar(360) NOT NULL, image bytea NOT NULL, sound bytea,
    shown boolean NOT NULL DEFAULT false,
    UNIQUE(room,round_no,author)
);
CREATE TABLE IF NOT EXISTS meme_votes (
    entry bigint REFERENCES meme_entries(id) ON DELETE CASCADE,
    voter bigint REFERENCES members(id),
    funny boolean NOT NULL, PRIMARY KEY(entry,voter)
);
CREATE TABLE IF NOT EXISTS meme_final_votes (
    room bigint REFERENCES meme_rooms(id) ON DELETE CASCADE,
    voter bigint REFERENCES members(id),
    entry bigint NOT NULL REFERENCES meme_entries(id) ON DELETE CASCADE,
    PRIMARY KEY(room,voter)
);
