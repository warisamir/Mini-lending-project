package com.waris.lending.loan.knowledge;

import java.util.Arrays;
import java.util.List;

import com.waris.lending.loan.agent.Embeddings;
import com.zaxxer.hikari.HikariDataSource;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Finds clauses by their meaning, with pgvector. Opens its own small pool on the knowledge database, which connects on
 * first use, so lending starts and runs without it.
 */
@Component
class VectorIndex implements DisposableBean {

    private final Embeddings embeddings;
    private final HikariDataSource database = new HikariDataSource();
    private final JdbcClient jdbc = JdbcClient.create(database);
    private final TransactionTemplate transaction = new TransactionTemplate(new JdbcTransactionManager(database));

    VectorIndex(KnowledgeSettings settings, ObjectProvider<Embeddings> embeddings) {
        this.embeddings = embeddings.getIfAvailable();
        database.setPoolName("knowledge-pool");
        database.setJdbcUrl(settings.databaseUrl());
        database.setUsername(settings.databaseUser());
        database.setPassword(settings.databasePassword());
        database.setMaximumPoolSize(3);
        database.setConnectionTimeout(3000);
        database.addDataSourceProperty("options", "-c statement_timeout=5000");
    }

    /** Without an embedding model there is nothing to search with. */
    boolean isAvailable() {
        return embeddings != null;
    }

    boolean holds(String version, int clauses) {
        Flyway.configure(getClass().getClassLoader()).dataSource(database).locations("classpath:db/knowledge").load()
                .migrate();
        return count(version) == clauses;
    }

    void replace(String version, List<Clause> clauses) {
        List<float[]> vectors = embeddings.embed(clauses.stream().map(clause -> clause.title() + ". " + clause.text())
                .toList());
        transaction.executeWithoutResult(status -> {
            jdbc.sql("DELETE FROM policy_embedding").update();
            for (int i = 0; i < clauses.size(); i++) {
                jdbc.sql("""
                        INSERT INTO policy_embedding (clause_id, index_version, embedding)
                        VALUES (?, ?, CAST(? AS vector))""")
                        .params(clauses.get(i).id(), stored(version), Arrays.toString(vectors.get(i))).update();
            }
        });
    }

    /** Ids of the best clauses, best first. */
    List<String> search(String version, String question, int limit) {
        if (count(version) == 0) {
            throw new IllegalStateException("The vector index is not built yet");
        }
        return jdbc.sql("""
                SELECT clause_id FROM policy_embedding WHERE index_version = ?
                ORDER BY embedding <=> CAST(? AS vector), clause_id LIMIT ?""")
                .params(stored(version), Arrays.toString(embeddings.embed(List.of(question)).get(0)), limit)
                .query(String.class).list();
    }

    @Override
    public void destroy() {
        database.close();
    }

    private int count(String version) {
        return jdbc.sql("SELECT count(*) FROM policy_embedding WHERE index_version = ?").param(stored(version))
                .query(Integer.class).single();
    }

    /** Vectors of different models cannot be compared, so the model is part of the version. */
    private String stored(String version) {
        return version + ":" + embeddings.model();
    }

}
