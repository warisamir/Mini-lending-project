-- Can be rebuilt at any time. Holds no clause text: that always comes from the application itself.
-- No vector index: with some dozens of rows an exact search is fast and misses nothing.
CREATE TABLE policy_embedding (
    clause_id     VARCHAR(20)  PRIMARY KEY,
    index_version VARCHAR(200) NOT NULL,
    embedding     VECTOR(1024) NOT NULL
);
