package com.simplejavaagent.model;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.simplejavaagent.account.SecretBox;
import com.simplejavaagent.model.Provider.Kind;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ProviderRepository {

    private final JdbcClient jdbc;
    private final SecretBox secrets;

    ProviderRepository(JdbcClient jdbc, SecretBox secrets) {
        this.jdbc = jdbc;
        this.secrets = secrets;
    }

    public List<Provider> findAll() {
        return jdbc.sql("SELECT * FROM provider ORDER BY lower(name)").query(this::map).list();
    }

    public Optional<Provider> find(UUID id) {
        return jdbc.sql("SELECT * FROM provider WHERE id = :id").param("id", id).query(this::map).optional();
    }

    /** Creates the provider, or updates the one with the same id. */
    public void save(Provider provider) {
        jdbc.sql("""
                INSERT INTO provider (id, name, kind, base_url, api_key)
                VALUES (:id, :name, :kind, :baseUrl, :apiKey)
                ON CONFLICT (id) DO UPDATE SET
                    name = excluded.name, kind = excluded.kind,
                    base_url = excluded.base_url, api_key = excluded.api_key
                """)
                .param("id", provider.id()).param("name", provider.name()).param("kind", provider.kind().name())
                .param("baseUrl", provider.baseUrl()).param("apiKey", secrets.encrypt(provider.apiKey()))
                .update();
    }

    public boolean delete(UUID id) {
        return jdbc.sql("DELETE FROM provider WHERE id = :id").param("id", id).update() > 0;
    }

    private Provider map(ResultSet row, int index) throws SQLException {
        return new Provider(row.getObject("id", UUID.class), row.getString("name"),
                Kind.valueOf(row.getString("kind")), row.getString("base_url"),
                secrets.decrypt(row.getString("api_key")));
    }
}
