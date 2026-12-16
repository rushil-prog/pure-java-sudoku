package sudoku;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.Executors;

/**
 * Main entry point for the pure-Java Sudoku web application.
 *
 * <p>Starts Java's built-in {@link HttpServer} on port 8080 (configurable via
 * the first command-line argument) so a single Java process serves both the
 * REST API ({@code /api/*}) and the static frontend files ({@code frontend/}).
 */
public class Main {

    private static final int DEFAULT_PORT = 8080;

    public static void main(String[] args) throws IOException {
        int port = DEFAULT_PORT;
        if (args.length > 0) {
            try {
                port = Integer.parseInt(args[0]);
            } catch (NumberFormatException ignored) {
                System.err.println("Invalid port argument '" + args[0] + "', falling back to " + DEFAULT_PORT);
            }
        }

        // Locate the frontend directory whether launched from project root or backend/
        Path frontendDir = resolveFrontendDir();
        Path projectRoot = frontendDir.getParent() != null ? frontendDir.getParent() : Paths.get(".").toAbsolutePath();
        Path bestTimesFile = projectRoot.resolve("best_times.json");

        SudokuGenerator generator = new SudokuGenerator();
        BestTimeStore bestTimeStore = new BestTimeStore(bestTimesFile);
        GameHandler handler = new GameHandler(generator, bestTimeStore, frontendDir);

        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/", handler);
        // Thread pool handles multiple browser requests concurrently without blocking
        server.setExecutor(Executors.newFixedThreadPool(8));
        server.start();

        System.out.println("===================================================");
        System.out.println("  Pure-Java Sudoku Server is running!");
        System.out.println("  Open in browser:  http://localhost:" + port);
        System.out.println("  Frontend folder:  " + frontendDir.toAbsolutePath());
        System.out.println("  Best times file:  " + bestTimesFile.toAbsolutePath());
        System.out.println("  Press Ctrl+C to stop.");
        System.out.println("===================================================");
    }

    /**
     * Resolves the {@code frontend/} directory cleanly regardless of whether the
     * student runs {@code java} from the project root or from {@code backend/}.
     */
    private static Path resolveFrontendDir() {
        Path fromRoot = Paths.get("frontend").toAbsolutePath().normalize();
        if (Files.isDirectory(fromRoot)) {
            return fromRoot;
        }
        Path fromBackend = Paths.get("..", "frontend").toAbsolutePath().normalize();
        if (Files.isDirectory(fromBackend)) {
            return fromBackend;
        }
        return fromRoot;
    }
}
