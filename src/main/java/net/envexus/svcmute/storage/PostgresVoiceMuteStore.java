package net.envexus.svcmute.storage;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/** Dedicated PostgreSQL authority for voice-only sanctions. */
public final class PostgresVoiceMuteStore implements AutoCloseable {
    private final HikariDataSource dataSource;

    public PostgresVoiceMuteStore(
            String jdbcUrl,
            String username,
            String password,
            int maximumPoolSize,
            long connectionTimeoutMillis
    ) {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(jdbcUrl);
        config.setDriverClassName("net.envexus.svcmute.lib.postgresql.Driver");
        config.setUsername(username);
        config.setPassword(password);
        config.setMaximumPoolSize(Math.max(2, maximumPoolSize));
        config.setMinimumIdle(0);
        config.setConnectionTimeout(Math.max(1_000L, connectionTimeoutMillis));
        config.setInitializationFailTimeout(-1L);
        config.setPoolName("SVCMutePostgres");
        dataSource = new HikariDataSource(config);
    }

    public void initializeSchema() throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                // CREATE TABLE IF NOT EXISTS can still race in PostgreSQL's system
                // catalogs when several fresh shards bootstrap simultaneously.
                statement.execute("SELECT pg_advisory_xact_lock(8313963637896086389)");
                statement.execute("""
                        CREATE TABLE IF NOT EXISTS svcmute_players (
                            uuid UUID PRIMARY KEY,
                            current_name VARCHAR(16) NOT NULL,
                            normalized_name VARCHAR(16) NOT NULL UNIQUE,
                            updated_at BIGINT NOT NULL
                        )
                        """);
                statement.execute("""
                        CREATE TABLE IF NOT EXISTS svcmute_active_mutes (
                            id BIGSERIAL PRIMARY KEY,
                            uuid UUID NOT NULL UNIQUE,
                            player_name VARCHAR(16) NOT NULL,
                            unmute_time BIGINT NOT NULL,
                            reason TEXT NOT NULL,
                            executor VARCHAR(64) NOT NULL,
                            created_at BIGINT NOT NULL
                        )
                        """);
                statement.execute("""
                        CREATE INDEX IF NOT EXISTS svcmute_active_mutes_until_idx
                        ON svcmute_active_mutes (unmute_time)
                        """);
                statement.execute("""
                        CREATE TABLE IF NOT EXISTS svcmute_history (
                            id BIGSERIAL PRIMARY KEY,
                            uuid UUID NOT NULL,
                            player_name VARCHAR(16) NOT NULL,
                            action VARCHAR(16) NOT NULL,
                            action_timestamp BIGINT NOT NULL,
                            unmute_time BIGINT NOT NULL,
                            duration VARCHAR(32) NOT NULL,
                            reason TEXT NOT NULL,
                            executor VARCHAR(64) NOT NULL
                        )
                        """);
                statement.execute("""
                        CREATE INDEX IF NOT EXISTS svcmute_history_uuid_timestamp_idx
                        ON svcmute_history (uuid, action_timestamp DESC)
                        """);
                connection.commit();
            } catch (SQLException exception) {
                connection.rollback();
                throw exception;
            }
        }
    }

    public void recordPlayer(PlayerIdentity identity, long now) throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                upsertPlayer(connection, identity, now);
                connection.commit();
            } catch (SQLException exception) {
                connection.rollback();
                throw exception;
            }
        }
    }

    public Optional<PlayerIdentity> resolvePlayer(String name) throws SQLException {
        String sql = """
                SELECT uuid, current_name
                FROM svcmute_players
                WHERE normalized_name=?
                """;
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, normalizeName(name));
            try (ResultSet results = statement.executeQuery()) {
                if (!results.next()) {
                    return Optional.empty();
                }
                return Optional.of(new PlayerIdentity(
                        results.getObject("uuid", UUID.class),
                        results.getString("current_name")
                ));
            }
        }
    }

    public void mute(
            PlayerIdentity target,
            long unmuteTime,
            String duration,
            String reason,
            String executor,
            long now
    ) throws SQLException {
        String upsertMute = """
                INSERT INTO svcmute_active_mutes
                    (uuid, player_name, unmute_time, reason, executor, created_at)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (uuid) DO UPDATE SET
                    player_name=EXCLUDED.player_name,
                    unmute_time=EXCLUDED.unmute_time,
                    reason=EXCLUDED.reason,
                    executor=EXCLUDED.executor,
                    created_at=EXCLUDED.created_at
                """;
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                upsertPlayer(connection, target, now);
                try (PreparedStatement statement = connection.prepareStatement(upsertMute)) {
                    statement.setObject(1, target.uuid());
                    statement.setString(2, target.name());
                    statement.setLong(3, unmuteTime);
                    statement.setString(4, normalizeReason(reason));
                    statement.setString(5, executor);
                    statement.setLong(6, now);
                    statement.executeUpdate();
                }
                insertHistory(
                        connection,
                        target,
                        "MUTE",
                        now,
                        unmuteTime,
                        duration,
                        normalizeReason(reason),
                        executor
                );
                connection.commit();
            } catch (SQLException exception) {
                connection.rollback();
                throw exception;
            }
        }
    }

    public boolean unmute(PlayerIdentity target) throws SQLException {
        String delete = """
                DELETE FROM svcmute_active_mutes
                WHERE uuid=?
                """;
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                try (PreparedStatement statement = connection.prepareStatement(delete)) {
                    statement.setObject(1, target.uuid());
                    if (statement.executeUpdate() == 0) {
                        connection.rollback();
                        return false;
                    }
                }
                connection.commit();
                return true;
            } catch (SQLException exception) {
                connection.rollback();
                throw exception;
            }
        }
    }

    public List<VoiceMute> loadActiveMutes(long now) throws SQLException {
        String deleteExpired = """
                DELETE FROM svcmute_active_mutes
                WHERE unmute_time > 0 AND unmute_time <= ?
                """;
        String select = """
                SELECT id, uuid, player_name, unmute_time, reason, executor, created_at
                FROM svcmute_active_mutes
                WHERE unmute_time <= 0 OR unmute_time > ?
                ORDER BY lower(player_name), id
                """;
        try (Connection connection = dataSource.getConnection()) {
            try (PreparedStatement statement = connection.prepareStatement(deleteExpired)) {
                statement.setLong(1, now);
                statement.executeUpdate();
            }
            try (PreparedStatement statement = connection.prepareStatement(select)) {
                statement.setLong(1, now);
                try (ResultSet results = statement.executeQuery()) {
                    List<VoiceMute> mutes = new ArrayList<>();
                    while (results.next()) {
                        mutes.add(readMute(results));
                    }
                    return List.copyOf(mutes);
                }
            }
        }
    }

    public List<VoiceMuteHistoryEntry> loadHistory(UUID uuid, int limit, int offset) throws SQLException {
        String sql = """
                SELECT id, uuid, player_name, action, action_timestamp, unmute_time,
                       duration, reason, executor
                FROM svcmute_history
                WHERE uuid=?
                ORDER BY action_timestamp DESC, id DESC
                LIMIT ? OFFSET ?
                """;
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, uuid);
            statement.setInt(2, Math.max(1, limit));
            statement.setInt(3, Math.max(0, offset));
            try (ResultSet results = statement.executeQuery()) {
                List<VoiceMuteHistoryEntry> entries = new ArrayList<>();
                while (results.next()) {
                    entries.add(new VoiceMuteHistoryEntry(
                            results.getLong("id"),
                            results.getObject("uuid", UUID.class),
                            results.getString("player_name"),
                            results.getString("action"),
                            results.getLong("action_timestamp"),
                            results.getLong("unmute_time"),
                            results.getString("duration"),
                            results.getString("reason"),
                            results.getString("executor")
                    ));
                }
                return List.copyOf(entries);
            }
        }
    }

    public int countHistory(UUID uuid) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT count(*) FROM svcmute_history WHERE uuid=?")) {
            statement.setObject(1, uuid);
            try (ResultSet results = statement.executeQuery()) {
                results.next();
                return results.getInt(1);
            }
        }
    }

    private void upsertPlayer(Connection connection, PlayerIdentity identity, long now) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                DELETE FROM svcmute_players
                WHERE normalized_name=? AND uuid<>?
                """)) {
            statement.setString(1, normalizeName(identity.name()));
            statement.setObject(2, identity.uuid());
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO svcmute_players (uuid, current_name, normalized_name, updated_at)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (uuid) DO UPDATE SET
                    current_name=EXCLUDED.current_name,
                    normalized_name=EXCLUDED.normalized_name,
                    updated_at=EXCLUDED.updated_at
                """)) {
            statement.setObject(1, identity.uuid());
            statement.setString(2, identity.name());
            statement.setString(3, normalizeName(identity.name()));
            statement.setLong(4, now);
            statement.executeUpdate();
        }
    }

    private void insertHistory(
            Connection connection,
            PlayerIdentity target,
            String action,
            long timestamp,
            long unmuteTime,
            String duration,
            String reason,
            String executor
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO svcmute_history
                    (uuid, player_name, action, action_timestamp, unmute_time,
                     duration, reason, executor)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            statement.setObject(1, target.uuid());
            statement.setString(2, target.name());
            statement.setString(3, action);
            statement.setLong(4, timestamp);
            statement.setLong(5, unmuteTime);
            statement.setString(6, duration);
            statement.setString(7, reason);
            statement.setString(8, executor);
            statement.executeUpdate();
        }
    }

    private VoiceMute readMute(ResultSet results) throws SQLException {
        return new VoiceMute(
                results.getLong("id"),
                results.getObject("uuid", UUID.class),
                results.getString("player_name"),
                results.getLong("unmute_time"),
                results.getString("reason"),
                results.getString("executor"),
                results.getLong("created_at")
        );
    }

    private static String normalizeName(String name) {
        return name.trim().toLowerCase(Locale.ROOT);
    }

    private static String normalizeReason(String reason) {
        return reason == null || reason.isBlank() ? "No reason provided" : reason;
    }

    @Override
    public void close() {
        dataSource.close();
    }
}
