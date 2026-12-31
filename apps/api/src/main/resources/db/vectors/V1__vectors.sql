-- The vector database of GPW-153: a copy of texts that live somewhere else. It is not the database of the
-- auctions, whose migrations are in db/migration.
create extension if not exists vector;

create table vectors (
    collection  text        not null,
    id          text        not null,
    -- SHA-256 of the model and the text: when one of them changes, the embedding is asked for again.
    fingerprint text        not null,
    embedding   vector(768) not null,
    primary key (collection, id)
);
