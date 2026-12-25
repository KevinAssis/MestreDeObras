package dev.buildmcp;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Consumer;

final class Mailbox implements AutoCloseable {
    private static final int MAX_REQUEST = 32_768;
    private static final String REQUEST = "request-[0-9a-f]{32}\\.json";
    private static final String RESPONSE = "response-[0-9a-f]{32}\\.json";
    private static final Gson JSON = new Gson();

    private final Path directory;
    private final FileChannel lock;
    private final String instance = UUID.randomUUID().toString();
    private final Thread worker;
    private volatile boolean open = true;

    Mailbox(BiFunction<String, JsonObject, Object> handler, Consumer<Exception> log) throws IOException {
        String override = System.getenv("HYTALE_BUILD_MCP_DIR");
        directory = (override == null || override.isBlank()
            ? Path.of(System.getProperty("user.home"), ".hytale-build-mcp") : Path.of(override)).toAbsolutePath();
        var permissions = PosixFilePermissions.fromString("rwx------");
        try {
            Files.createDirectory(directory, PosixFilePermissions.asFileAttribute(permissions));
        } catch (java.nio.file.FileAlreadyExistsException ignored) {
            // A clean restart reuses the private mailbox.
        }
        var owner = directory.getFileSystem().getUserPrincipalLookupService()
            .lookupPrincipalByName(System.getProperty("user.name"));
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)
            || !Files.getOwner(directory, LinkOption.NOFOLLOW_LINKS).equals(owner)
            || !Files.getPosixFilePermissions(directory, LinkOption.NOFOLLOW_LINKS).equals(permissions)) {
            throw new IOException("A caixa precisa pertencer ao usuário do Java e ter modo 0700: " + directory);
        }
        lock = FileChannel.open(directory.resolve("server.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE,
            LinkOption.NOFOLLOW_LINKS);
        try {
            if (lock.tryLock() == null) throw new IOException("Outro servidor está usando " + directory);
            publish("ready.json", Map.of("instance", instance, "pid", ProcessHandle.current().pid()));
        } catch (IOException | RuntimeException error) {
            lock.close();
            throw error;
        }
        worker = Thread.ofPlatform().daemon().name("build-mcp-bridge").start(() -> run(handler, log));
    }

    Path path() { return directory; }

    private void run(BiFunction<String, JsonObject, Object> handler, Consumer<Exception> log) {
        long cleanupAt = 0;
        while (open) {
            long now = System.currentTimeMillis();
            boolean cleanup = now >= cleanupAt;
            if (cleanup) cleanupAt = now + 60_000;
            try (var paths = Files.newDirectoryStream(directory, "*.json")) {
                for (Path path : paths) {
                    if (!open) break;
                    String name = path.getFileName().toString();
                    if (name.matches(REQUEST)) process(path, name, handler, log);
                    if (cleanup && name.matches(RESPONSE) && now - Files.getLastModifiedTime(path).toMillis() > 60_000) {
                        Files.deleteIfExists(path);
                    }
                }
            } catch (IOException error) {
                if (open) log.accept(error);
            }
            try {
                Thread.sleep(75);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private void process(Path file, String name, BiFunction<String, JsonObject, Object> handler, Consumer<Exception> log) {
        Object result;
        try {
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
                || Files.size(file) > MAX_REQUEST || System.currentTimeMillis() - Files.getLastModifiedTime(file).toMillis() > 15_000) {
                Files.deleteIfExists(file);
                return;
            }
            JsonObject request = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            Files.delete(file);
            if (!instance.equals(Input.string(request, "instance", ""))) return;
            String tool = Input.string(request, "tool", "");
            result = handler.apply(tool, request.getAsJsonObject("arguments"));
        } catch (java.nio.file.NoSuchFileException cancelled) {
            return;
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            result = Map.of("error", invalid.getMessage() == null ? "Pedido inválido." : invalid.getMessage());
        } catch (Exception error) {
            log.accept(error);
            result = Map.of("error", error instanceof IllegalStateException && error.getMessage() != null
                ? error.getMessage() : "Falha interna. Consulte o log do servidor.");
        } finally {
            try { Files.deleteIfExists(file); } catch (IOException error) { log.accept(error); }
        }
        try {
            if (open) publish(name.replaceFirst("^request-", "response-"), result);
        } catch (IOException error) {
            if (open) log.accept(error);
        }
    }

    private void publish(String name, Object value) throws IOException {
        Path temp = Files.createTempFile(directory, ".out-", ".tmp",
            PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        try {
            Files.writeString(temp, JSON.toJson(value), StandardCharsets.UTF_8);
            Files.move(temp, directory.resolve(name), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    @Override
    public void close() throws IOException {
        open = false;
        worker.interrupt();
        try {
            Files.deleteIfExists(directory.resolve("ready.json"));
        } finally {
            lock.close();
        }
    }
}
