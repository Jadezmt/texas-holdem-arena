-- Texas Hold'em ----------------------------------------------------------------
-- The game changed from a three-card showdown to No-Limit Texas Hold'em. Matches played
-- before the change are kept, and marked so nobody tries to read their log as poker hands.
alter table matches add column variant varchar(16) not null default 'THREE_CARD';
-- Only the rows that already existed are three-card matches; new ones must say what they are.
alter table matches alter column variant drop default;
alter table matches add constraint ck_matches_variant check (variant in ('THREE_CARD', 'HOLDEM'));

-- A match is now a number of hands at fixed blinds. For the old matches these columns keep
-- their old meaning: rounds played and the ante.
alter table matches rename column rounds to hands;
alter table matches rename column ante to big_blind;
alter table matches alter column big_blind drop default;

-- Every hand's board, pots and shown cards, still one document written once and read whole.
alter table matches rename column round_log to hand_log;
