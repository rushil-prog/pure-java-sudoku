package sudoku;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * GameHandler processes all REST API endpoints ({@code /api/*}) and serves
 * the static frontend files ({@code index.html}, {@code styles.css}, {@code app.js})
 * from the single Java HTTP server.
 *
 * <p>Supported Endpoints:
 * - {@code GET  /api/new-game?difficulty=easy|medium|hard}
 * - {@code POST /api/validate}
 * - {@code POST /api/hint}
 * - {@code GET  /api/best-times}
 * - {@code POST /api/best-times}
 * - {@code GET  /*} (Static frontend assets)
 */
public class GameHandler implements HttpHandler {

    private static final int MAX_STORED_SESSIONS = 200;
    private static final String ID_CHARS = "abcdefghjkmnpqrstuvwxyz23456789";

    private final SudokuGenerator generator;
    private final BestTimeStore bestTimeStore;
    private final Path frontendDir;
    private final Random random = new SecureRandom();

    // Thread-safe LRU-style map that automatically evicts the oldest game after 200 sessions
    private final Map<String, GameSession> sessions = Collections.synchronizedMap(
            new LinkedHashMap<String, GameSession>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, GameSession> eldest) {
                    return size() > MAX_STORED_SESSIONS;
                }
            }
    );

    public GameHandler(SudokuGenerator generator, BestTimeStore bestTimeStore, Path frontendDir) {
        this.generator = generator;
        this.bestTimeStore = bestTimeStore;
        this.frontendDir = frontendDir;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod().toUpperCase();
        String path = exchange.getRequestURI().getPath();

        // Allow CORS preflight gracefully (even though frontend is served from same origin)
        if ("OPTIONS".equals(method)) {
            addCommonHeaders(exchange, "application/json; charset=utf-8");
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
            return;
        }

        try {
            if ("/api/new-game".equals(path)) {
                handleNewGame(exchange, method);
            } else if ("/api/validate".equals(path)) {
                handleValidate(exchange, method);
            } else if ("/api/hint".equals(path)) {
                handleHint(exchange, method);
            } else if ("/api/best-times".equals(path)) {
                handleBestTimes(exchange, method);
            } else if (path.startsWith("/api/")) {
                sendJson(exchange, 404, "{\"error\":\"Unknown API endpoint\"}");
            } else {
                handleStaticFile(exchange, method, path);
            }
        } catch (IllegalArgumentException e) {
            sendJson(exchange, 400, "{\"error\":\"" + JsonHelper.escape(e.getMessage()) + "\"}");
        } catch (Exception e) {
            e.printStackTrace();
            sendJson(exchange, 500, "{\"error\":\"Internal server error\"}");
        }
    }

    /**
     * GET /api/new-game?difficulty=easy|medium|hard
     * Generates a fresh unique Sudoku puzzle, stores its solution in memory,
     * and returns the puzzle + current personal best time for that difficulty.
     */
    private void handleNewGame(HttpExchange exchange, String method) throws IOException {
        if (!"GET".equals(method)) {
            sendJson(exchange, 405, "{\"error\":\"Method not allowed. Use GET.\"}");
            return;
        }

        String requestedDifficulty = getQueryParam(exchange.getRequestURI(), "difficulty");
        SudokuGenerator.GeneratedPuzzle generated = generator.generate(requestedDifficulty);

        String gameId = generateGameId();
        GameSession session = new GameSession(
                gameId,
                generated.difficulty,
                generated.puzzle,
                generated.solution
        );
        sessions.put(gameId, session);

        Integer bestTime = bestTimeStore.getBestTime(generated.difficulty);

        String response = "{"
                + "\"gameId\":\"" + gameId + "\","
                + "\"difficulty\":\"" + generated.difficulty + "\","
                + "\"puzzle\":" + JsonHelper.boardToJson(generated.puzzle) + ","
                + "\"bestTimeSeconds\":" + (bestTime == null ? "null" : bestTime)
                + "}";

        sendJson(exchange, 200, response);
    }

    /**
     * POST /api/validate
     * Body: { "gameId": "...", "board": [[...]] }
     * Checks rule conflicts (duplicate digits in any row, column, or 3x3 box)
     * and determines whether the puzzle is completely and accurately solved.
     */
    private void handleValidate(HttpExchange exchange, String method) throws IOException {
        if (!"POST".equals(method)) {
            sendJson(exchange, 405, "{\"error\":\"Method not allowed. Use POST.\"}");
            return;
        }

        String body = readRequestBody(exchange);
        String gameId = JsonHelper.extractString(body, "gameId");
        int[][] board = JsonHelper.extractBoard(body);

        List<int[]> conflicts = SudokuSolver.findConflicts(board);
        boolean solved = SudokuSolver.isCompletelySolved(board);

        // If a stored session exists, also verify the completed board matches its solution
        GameSession session = gameId == null ? null : sessions.get(gameId);
        if (solved && session != null) {
            int[][] expected = session.getSolution();
            outer:
            for (int r = 0; r < SudokuSolver.GRID_SIZE; r++) {
                for (int c = 0; c < SudokuSolver.GRID_SIZE; c++) {
                    if (board[r][c] != expected[r][c]) {
                        solved = false;
                        break outer;
                    }
                }
            }
        }

        String response = "{"
                + "\"valid\":" + conflicts.isEmpty() + ","
                + "\"conflicts\":" + JsonHelper.coordsListToJson(conflicts) + ","
                + "\"solved\":" + solved
                + "}";

        sendJson(exchange, 200, response);
    }

    /**
     * POST /api/hint
     * Body: { "gameId": "...", "board": [[...]], "preferredRow": 0, "preferredCol": 0 }
     * Returns one valid cell from the Java-computed solution:
     * { "row": 2, "col": 4, "value": 7 }.
     *
     * Priority order:
     * 1. If the user selected a specific empty or incorrect cell, hint that cell.
     * 2. Otherwise, fix an incorrect cell first (so the player isn't stuck).
     * 3. Otherwise, reveal a random empty cell.
     */
    private void handleHint(HttpExchange exchange, String method) throws IOException {
        if (!"POST".equals(method)) {
            sendJson(exchange, 405, "{\"error\":\"Method not allowed. Use POST.\"}");
            return;
        }

        String body = readRequestBody(exchange);
        String gameId = JsonHelper.extractString(body, "gameId");
        int[][] board = JsonHelper.extractBoard(body);
        Integer preferredRow = JsonHelper.extractNullableInt(body, "preferredRow");
        Integer preferredCol = JsonHelper.extractNullableInt(body, "preferredCol");

        int[][] solution;
        GameSession session = gameId == null ? null : sessions.get(gameId);

        if (session != null) {
            solution = session.getSolution();
        } else {
            // Fallback: if server restarted mid-game, solve the current board with backtracking
            solution = SudokuSolver.copyBoard(board);
            if (!SudokuSolver.solve(solution)) {
                sendJson(exchange, 404, "{\"error\":\"Game session not found and board has conflicts\"}");
                return;
            }
        }

        // 1. Check if the player's currently selected cell needs a hint
        if (preferredRow != null && preferredCol != null
                && preferredRow >= 0 && preferredRow < SudokuSolver.GRID_SIZE
                && preferredCol >= 0 && preferredCol < SudokuSolver.GRID_SIZE
                && board[preferredRow][preferredCol] != solution[preferredRow][preferredCol]) {
            String response = "{"
                    + "\"row\":" + preferredRow + ","
                    + "\"col\":" + preferredCol + ","
                    + "\"value\":" + solution[preferredRow][preferredCol]
                    + "}";
            sendJson(exchange, 200, response);
            return;
        }

        // 2. Collect all incorrect cells and all empty cells
        List<int[]> wrongCells = new ArrayList<>();
        List<int[]> emptyCells = new ArrayList<>();

        for (int r = 0; r < SudokuSolver.GRID_SIZE; r++) {
            for (int c = 0; c < SudokuSolver.GRID_SIZE; c++) {
                if (board[r][c] == 0) {
                    emptyCells.add(new int[]{r, c});
                } else if (board[r][c] != solution[r][c]) {
                    wrongCells.add(new int[]{r, c});
                }
            }
        }

        int[] target;
        if (!wrongCells.isEmpty()) {
            target = wrongCells.get(random.nextInt(wrongCells.size()));
        } else if (!emptyCells.isEmpty()) {
            target = emptyCells.get(random.nextInt(emptyCells.size()));
        } else {
            sendJson(exchange, 200, "{\"row\":-1,\"col\":-1,\"value\":0,\"message\":\"Puzzle is already complete\"}");
            return;
        }

        String response = "{"
                + "\"row\":" + target[0] + ","
                + "\"col\":" + target[1] + ","
                + "\"value\":" + solution[target[0]][target[1]]
                + "}";
        sendJson(exchange, 200, response);
    }

    /**
     * GET  /api/best-times -> returns { "easy": ..., "medium": ..., "hard": ... }
     * POST /api/best-times -> accepts { "difficulty": "medium", "timeSeconds": 185 }
     *                         and updates the record only if faster than the stored best.
     */
    private void handleBestTimes(HttpExchange exchange, String method) throws IOException {
        if ("GET".equals(method)) {
            sendJson(exchange, 200, JsonHelper.bestTimesToJson(bestTimeStore.getAllBestTimes()));
            return;
        }

        if ("POST".equals(method)) {
            String body = readRequestBody(exchange);
            String difficulty = SudokuGenerator.normalizeDifficulty(JsonHelper.extractString(body, "difficulty"));
            Integer timeSeconds = JsonHelper.extractNullableInt(body, "timeSeconds");
            if (timeSeconds == null) {
                timeSeconds = JsonHelper.extractNullableInt(body, "seconds");
            }
            if (timeSeconds == null || timeSeconds <= 0) {
                throw new IllegalArgumentException("Valid positive 'timeSeconds' is required");
            }

            boolean isNewBest = bestTimeStore.recordTime(difficulty, timeSeconds);
            Integer currentBest = bestTimeStore.getBestTime(difficulty);

            String response = "{"
                    + "\"difficulty\":\"" + difficulty + "\","
                    + "\"bestTimeSeconds\":" + (currentBest == null ? "null" : currentBest) + ","
                    + "\"isNewBest\":" + isNewBest + ","
                    + "\"bestTimes\":" + JsonHelper.bestTimesToJson(bestTimeStore.getAllBestTimes())
                    + "}";
            sendJson(exchange, 200, response);
            return;
        }

        sendJson(exchange, 405, "{\"error\":\"Method not allowed. Use GET or POST.\"}");
    }

    /**
     * Serves static frontend files (index.html, styles.css, app.js, etc.)
     * with basic path-traversal protection.
     */
    private void handleStaticFile(HttpExchange exchange, String method, String requestPath) throws IOException {
        if (!"GET".equals(method) && !"HEAD".equals(method)) {
            sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }

        String cleanPath = "/".equals(requestPath) ? "index.html" : requestPath.replaceFirst("^/+", "");
        Path resolved = frontendDir.resolve(cleanPath).normalize();

        // Security check: ensure resolved file stays strictly inside frontendDir
        if (!resolved.startsWith(frontendDir.normalize()) || !Files.exists(resolved) || Files.isDirectory(resolved)) {
            sendText(exchange, 404, "text/plain; charset=utf-8", "404 Not Found");
            return;
        }

        String contentType = guessContentType(resolved.getFileName().toString());
        byte[] fileBytes = Files.readAllBytes(resolved);

        addCommonHeaders(exchange, contentType);
        if ("HEAD".equals(method)) {
            exchange.sendResponseHeaders(200, -1);
        } else {
            exchange.sendResponseHeaders(200, fileBytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(fileBytes);
            }
        }
        exchange.close();
    }

    private String generateGameId() {
        StringBuilder sb = new StringBuilder(8);
        for (int i = 0; i < 8; i++) {
            sb.append(ID_CHARS.charAt(random.nextInt(ID_CHARS.length())));
        }
        return sb.toString();
    }

    private String getQueryParam(URI uri, String key) {
        String query = uri.getRawQuery();
        if (query == null || query.isEmpty()) {
            return null;
        }
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                String k = URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8);
                if (key.equals(k)) {
                    return URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
                }
            }
        }
        return null;
    }

    private String readRequestBody(HttpExchange exchange) throws IOException {
        try (InputStream is = exchange.getRequestBody()) {
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private void sendJson(HttpExchange exchange, int statusCode, String json) throws IOException {
        sendText(exchange, statusCode, "application/json; charset=utf-8", json);
    }

    private void sendText(HttpExchange exchange, int statusCode, String contentType, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        addCommonHeaders(exchange, contentType);
        exchange.sendResponseHeaders(statusCode, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
        exchange.close();
    }

    private void addCommonHeaders(HttpExchange exchange, String contentType) {
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        exchange.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type");
    }

    private String guessContentType(String filename) {
        String lower = filename.toLowerCase();
        if (lower.endsWith(".html")) return "text/html; charset=utf-8";
        if (lower.endsWith(".css"))  return "text/css; charset=utf-8";
        if (lower.endsWith(".js"))   return "application/javascript; charset=utf-8";
        if (lower.endsWith(".svg"))  return "image/svg+xml";
        if (lower.endsWith(".png"))  return "image/png";
        if (lower.endsWith(".json")) return "application/json; charset=utf-8";
        return "application/octet-stream";
    }
}
