package id.azzam.server.core.storage;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

/**
 * Small YAML store that writes to a sibling temporary file before replacement.
 * This reduces the chance of a torn state/voucher file after a process interruption.
 */
public final class AtomicYamlStore {
    private final Path file;

    public AtomicYamlStore(Path file) {
        this.file = file;
    }

    public YamlConfiguration load() throws IOException {
        Files.createDirectories(file.getParent());
        if (!Files.exists(file)) {
            return new YamlConfiguration();
        }
        // Changed: fail closed on malformed persistent state instead of silently treating a damaged ledger as empty.
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.loadFromString(Files.readString(file, StandardCharsets.UTF_8));
        } catch (InvalidConfigurationException error) {
            throw new IOException("Invalid YAML in persistent file " + file + ": " + error.getMessage(), error);
        }
        return yaml;
    }

    public void save(YamlConfiguration yaml) throws IOException {
        Files.createDirectories(file.getParent());
        Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(
                temporary,
                yaml.saveToString(),
                StandardCharsets.UTF_8,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE
        );
        try {
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ignored) {
            // Changed: fall back to a same-filesystem replace when atomic rename is unavailable.
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public Path path() {
        return file;
    }
}
