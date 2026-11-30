package dev.ninetwofive.basics.storage;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.io.File;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;

/**
 * Connection pool plus a dedicated executor. Every query goes through {@link #supply} or {@link #run}, so no
 * database work ever happens on the server thread.
 */
public final class Database implements AutoCloseable {

    @FunctionalInterface
    public interface SqlFunction<T> {
        T apply(Connection connection) throws SQLException;
    }

    private final HikariDataSource dataSource;
    private final ExecutorService executor;
    private final boolean sqlite;
    private volatile dev.ninetwofive.basics.perf.Timings.Bucket timing;

    private Database(HikariDataSource dataSource, int threads, boolean sqlite) {
        this.dataSource = dataSource;
        this.sqlite = sqlite;
        this.executor = Executors.newFixedThreadPool(threads, Thread.ofPlatform().name("Basics-DB-", 0).daemon().factory());
    }

    public static @NotNull Database open(@NotNull ConfigurationSection storage, @NotNull File dataFolder) {
        HikariConfig config = new HikariConfig();
        config.setPoolName("NineTwoFiveBasics");
        boolean sqlite = !"mysql".equalsIgnoreCase(storage.getString("type", "sqlite"));
        int threads;
        if (sqlite) {
            // SQLite allows one writer at a time; a single connection and thread avoids lock contention.
            config.setJdbcUrl("jdbc:sqlite:" + new File(dataFolder, "data.db").getAbsolutePath());
            config.setMaximumPoolSize(1);
            config.addDataSourceProperty("journal_mode", "WAL");
            config.addDataSourceProperty("synchronous", "NORMAL");
            threads = 1;
        } else {
            ConfigurationSection mysql = storage.getConfigurationSection("mysql");
            if (mysql == null) {
                throw new IllegalStateException("storage.type is mysql but storage.mysql is missing");
            }
            config.setJdbcUrl("jdbc:mysql://" + mysql.getString("host", "localhost") + ":" + mysql.getInt("port", 3306)
                    + "/" + mysql.getString("database", "basics") + "?useSSL=false&allowPublicKeyRetrieval=true");
            config.setUsername(mysql.getString("username", "root"));
            config.setPassword(mysql.getString("password", ""));
            threads = Math.max(1, mysql.getInt("pool-size", 4));
            config.setMaximumPoolSize(threads);
        }
        return new Database(new HikariDataSource(config), threads, sqlite);
    }

    /** For tests: wraps an already configured data source. */
    static @NotNull Database of(@NotNull HikariDataSource dataSource, boolean sqlite) {
        return new Database(dataSource, 1, sqlite);
    }

    public void timeWith(@NotNull dev.ninetwofive.basics.perf.Timings.Bucket bucket) {
        this.timing = bucket;
    }

    public boolean isSqlite() {
        return sqlite;
    }

    public <T> @NotNull CompletableFuture<T> supply(@NotNull SqlFunction<T> work) {
        return CompletableFuture.supplyAsync(() -> {
            long start = System.nanoTime();
            try (Connection connection = dataSource.getConnection()) {
                return work.apply(connection);
            } catch (SQLException e) {
                throw new StorageException(e);
            } finally {
                var t = timing;
                if (t != null) {
                    t.add(System.nanoTime() - start);
                }
            }
        }, executor);
    }

    public @NotNull CompletableFuture<Void> run(@NotNull SqlFunction<?> work) {
        return supply(work).thenApply(ignored -> null);
    }

    /** Waits for queued writes (bounded), then closes the pool. Called from onDisable. */
    @Override
    public void close() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        dataSource.close();
    }

    public static final class StorageException extends RuntimeException {
        StorageException(SQLException cause) {
            super(cause);
        }
    }
}
