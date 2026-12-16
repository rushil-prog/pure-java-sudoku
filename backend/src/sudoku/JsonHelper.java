package sudoku;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * JsonHelper provides lightweight, zero-dependency JSON serialization and
 * parsing tailored specifically to the Sudoku API payloads.
 *
 * <p>Using standard Java without third-party libraries (like Jackson or Gson)
 * keeps compilation to a single {@code javac} command with zero setup.
 */
public class JsonHelper {

    /**
     * Escapes special characters for safe inclusion inside a JSON string.
     */
    public static String escape(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            switch (ch) {
                case '"':  sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n");  break;
                case '\r': sb.append("\\r");  break;
                case '\t': sb.append("\\t");  break;
                default:   sb.append(ch);     break;
            }
        }
        return sb.toString();
    }

    /**
     * Serializes a 9x9 integer grid into a JSON 2D array string.
     */
    public static String boardToJson(int[][] board) {
        StringBuilder sb = new StringBuilder(220);
        sb.append('[');
        for (int r = 0; r < board.length; r++) {
            if (r > 0) sb.append(',');
            sb.append('[');
            for (int c = 0; c < board[r].length; c++) {
                if (c > 0) sb.append(',');
                sb.append(board[r][c]);
            }
            sb.append(']');
        }
        sb.append(']');
        return sb.toString();
    }

    /**
     * Serializes a list of [row, col] coordinate pairs into a JSON 2D array.
     */
    public static String coordsListToJson(List<int[]> coords) {
        StringBuilder sb = new StringBuilder();
        sb.append('[');
        for (int i = 0; i < coords.size(); i++) {
            if (i > 0) sb.append(',');
            int[] pair = coords.get(i);
            sb.append('[').append(pair[0]).append(',').append(pair[1]).append(']');
        }
        sb.append(']');
        return sb.toString();
    }

    /**
     * Serializes the best-times map ({easy, medium, hard}) as pretty-printed JSON.
     */
    public static String bestTimesToJson(Map<String, Integer> bestTimes) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        String[] keys = {"easy", "medium", "hard"};
        for (int i = 0; i < keys.length; i++) {
            String key = keys[i];
            Integer val = bestTimes.get(key);
            sb.append("  \"").append(key).append("\": ");
            sb.append(val == null ? "null" : val);
            if (i < keys.length - 1) sb.append(',');
            sb.append('\n');
        }
        sb.append('}');
        return sb.toString();
    }

    /**
     * Extracts a string property value (e.g. "gameId": "abc123") from a flat JSON object.
     */
    public static String extractString(String json, String key) {
        if (json == null) return null;
        Pattern p = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"([^\"]*)\"");
        Matcher m = p.matcher(json);
        return m.find() ? m.group(1) : null;
    }

    /**
     * Extracts a nullable integer property (e.g. "timeSeconds": 184 or "hard": null).
     */
    public static Integer extractNullableInt(String json, String key) {
        if (json == null) return null;
        Pattern p = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*(-?\\d+|null)");
        Matcher m = p.matcher(json);
        if (!m.find()) {
            return null;
        }
        String raw = m.group(1);
        if ("null".equals(raw)) {
            return null;
        }
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Parses a 9x9 integer grid from the {@code "board": [[...], ...]} field of a JSON request.
     *
     * @throws IllegalArgumentException if the board is missing or not a valid 9x9 grid of digits 0..9
     */
    public static int[][] extractBoard(String json) {
        if (json == null) {
            throw new IllegalArgumentException("Empty JSON body");
        }

        Pattern keyPattern = Pattern.compile("\"board\"\\s*:\\s*\\[");
        Matcher keyMatcher = keyPattern.matcher(json);
        if (!keyMatcher.find()) {
            throw new IllegalArgumentException("Missing 'board' 9x9 array in JSON payload");
        }

        int startIdx = keyMatcher.end() - 1; // Position of opening '[' of the 2D array
        int depth = 0;
        int endIdx = -1;
        for (int i = startIdx; i < json.length(); i++) {
            char ch = json.charAt(i);
            if (ch == '[') depth++;
            else if (ch == ']') {
                depth--;
                if (depth == 0) {
                    endIdx = i;
                    break;
                }
            }
        }
        if (endIdx == -1) {
            throw new IllegalArgumentException("Malformed 'board' array in JSON payload");
        }

        String arrayContent = json.substring(startIdx, endIdx + 1);

        // Extract every row "[...]" inside the outer 2D array
        Pattern rowPattern = Pattern.compile("\\[([^\\[\\]]+)\\]");
        Matcher rowMatcher = rowPattern.matcher(arrayContent);

        int[][] board = new int[SudokuSolver.GRID_SIZE][SudokuSolver.GRID_SIZE];
        int rowCount = 0;

        while (rowMatcher.find()) {
            if (rowCount >= SudokuSolver.GRID_SIZE) {
                throw new IllegalArgumentException("Board has more than 9 rows");
            }
            String[] tokens = rowMatcher.group(1).trim().split("\\s*,\\s*");
            if (tokens.length != SudokuSolver.GRID_SIZE) {
                throw new IllegalArgumentException("Row " + rowCount + " must contain exactly 9 numbers");
            }
            for (int c = 0; c < SudokuSolver.GRID_SIZE; c++) {
                int val;
                try {
                    val = Integer.parseInt(tokens[c].trim());
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("Invalid integer at (" + rowCount + "," + c + ")");
                }
                if (val < 0 || val > 9) {
                    throw new IllegalArgumentException("Cell values must be between 0 and 9");
                }
                board[rowCount][c] = val;
            }
            rowCount++;
        }

        if (rowCount != SudokuSolver.GRID_SIZE) {
            throw new IllegalArgumentException("Board must contain exactly 9 rows (found " + rowCount + ")");
        }

        return board;
    }
}
