package sudoku;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * BestTimeStore persists personal best completion times (in seconds) per
 * difficulty level ("easy", "medium", "hard") to a local JSON file on disk
 * so records survive server restarts.
 *
 * <p>All read/write operations are {@code synchronized} so concurrent HTTP
 * requests cannot corrupt the file.
 */
public class BestTimeStore {

    private final Path storageFile;
    private final Map<String, Integer> bestTimes = new LinkedHashMap<>();

    public BestTimeStore(Path storageFile) {
        this.storageFile = storageFile;
        this.bestTimes.put("easy", null);
        this.bestTimes.put("medium", null);
        this.bestTimes.put("hard", null);
        loadFromDisk();
    }

    /**
     * Returns the current best time in seconds for a difficulty, or {@code null}
     * if the player has not completed that difficulty yet.
     */
    public synchronized Integer getBestTime(String difficulty) {
        return bestTimes.get(SudokuGenerator.normalizeDifficulty(difficulty));
    }

    /**
     * Returns a snapshot copy of all difficulty best times.
     */
    public synchronized Map<String, Integer> getAllBestTimes() {
        return new LinkedHashMap<>(bestTimes);
    }

    /**
     * Attempts to record a new completion time for the given difficulty.
     * Updates the stored record and writes to disk ONLY if {@code timeSeconds}
     * is strictly faster than the existing best time (or no record exists yet).
     *
     * @return {@code true} if a new personal best was set, {@code false} otherwise
     */
    public synchronized boolean recordTime(String rawDifficulty, int timeSeconds) {
        if (timeSeconds <= 0) {
            return false;
        }

        String difficulty = SudokuGenerator.normalizeDifficulty(rawDifficulty);
        Integer existing = bestTimes.get(difficulty);

        if (existing == null || timeSeconds < existing) {
            bestTimes.put(difficulty, timeSeconds);
            saveToDisk();
            return true;
        }
        return false;
    }

    private void loadFromDisk() {
        if (!Files.exists(storageFile)) {
            return;
        }
        try {
            String content = Files.readString(storageFile, StandardCharsets.UTF_8);
            for (String diff : new String[]{"easy", "medium", "hard"}) {
                Integer parsed = JsonHelper.extractNullableInt(content, diff);
                if (parsed != null && parsed > 0) {
                    bestTimes.put(diff, parsed);
                }
            }
        } catch (IOException e) {
            System.err.println("Warning: Could not read best times file: " + e.getMessage());
        }
    }

    private void saveToDisk() {
        try {
            if (storageFile.getParent() != null) {
                Files.createDirectories(storageFile.getParent());
            }
            String json = JsonHelper.bestTimesToJson(bestTimes);
            Files.writeString(storageFile, json, StandardCharsets.UTF_8);
        } catch (IOException e) {
            System.err.println("Warning: Could not save best times file: " + e.getMessage());
        }
    }
}
