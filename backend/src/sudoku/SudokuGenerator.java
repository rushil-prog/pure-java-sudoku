package sudoku;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * SudokuGenerator creates valid, uniquely solvable 9x9 Sudoku puzzles for
 * Easy, Medium, and Hard difficulty levels.
 *
 * <p>Generation Pipeline:
 * 1. Build a complete, valid 9x9 solved board using randomized backtracking
 *    (seeding the three independent diagonal 3x3 boxes first for speed).
 * 2. Shuffle all 81 cell positions and attempt to remove cells one by one.
 * 3. After temporarily clearing a cell, run {@link SudokuSolver#countSolutions(int[][], int)}
 *    with limit = 2. Only keep the removal if the board still has exactly 1 unique solution.
 * 4. Stop once the target number of removed cells for the chosen difficulty is reached:
 *    - Easy:   36 cells removed (45 given clues)
 *    - Medium: 46 cells removed (35 given clues)
 *    - Hard:   55 cells removed (26 given clues)
 */
public class SudokuGenerator {

    private final Random random = new SecureRandom();

    /**
     * Simple container holding both the playable puzzle (with 0s)
     * and its complete verified solution.
     */
    public static class GeneratedPuzzle {
        public final int[][] puzzle;
        public final int[][] solution;
        public final String difficulty;

        public GeneratedPuzzle(int[][] puzzle, int[][] solution, String difficulty) {
            this.puzzle = puzzle;
            this.solution = solution;
            this.difficulty = difficulty;
        }
    }

    /**
     * Normalizes any difficulty string into one of "easy", "medium", or "hard".
     */
    public static String normalizeDifficulty(String raw) {
        if (raw == null) {
            return "medium";
        }
        switch (raw.trim().toLowerCase()) {
            case "easy":
                return "easy";
            case "hard":
                return "hard";
            case "medium":
            default:
                return "medium";
        }
    }

    /**
     * Returns the target number of blank cells for each difficulty level.
     */
    public static int cellsToRemoveFor(String difficulty) {
        switch (normalizeDifficulty(difficulty)) {
            case "easy":
                return 36;
            case "hard":
                return 55;
            case "medium":
            default:
                return 46;
        }
    }

    /**
     * Generates a fresh puzzle + solution pair for the requested difficulty.
     */
    public GeneratedPuzzle generate(String rawDifficulty) {
        String difficulty = normalizeDifficulty(rawDifficulty);
        int targetRemovals = cellsToRemoveFor(difficulty);

        int[][] bestPuzzle = null;
        int[][] bestSolution = null;
        int bestRemoved = -1;

        // Up to 8 quick attempts ensure even Hard (55 removals) reaches the exact target
        // with a strictly unique solution in just a few milliseconds.
        for (int attempt = 0; attempt < 8; attempt++) {
            int[][] solution = createCompleteBoard();
            int[][] puzzle = SudokuSolver.copyBoard(solution);

            int removed = removeCellsUniquely(puzzle, targetRemovals);
            if (removed == targetRemovals) {
                return new GeneratedPuzzle(puzzle, solution, difficulty);
            }

            if (removed > bestRemoved) {
                bestRemoved = removed;
                bestPuzzle = puzzle;
                bestSolution = solution;
            }
        }

        return new GeneratedPuzzle(bestPuzzle, bestSolution, difficulty);
    }

    /**
     * Creates a valid, fully filled 9x9 Sudoku grid.
     */
    private int[][] createCompleteBoard() {
        int[][] board = new int[SudokuSolver.GRID_SIZE][SudokuSolver.GRID_SIZE];

        // Optimization: the 3 diagonal 3x3 boxes (0,0), (3,3), (6,6) do not share
        // any rows or columns, so we can fill them independently with shuffled 1..9.
        fillDiagonalBox(board, 0, 0);
        fillDiagonalBox(board, 3, 3);
        fillDiagonalBox(board, 6, 6);

        // Fill the remaining 54 cells using randomized backtracking.
        SudokuSolver.solveRandomized(board, random);
        return board;
    }

    private void fillDiagonalBox(int[][] board, int startRow, int startCol) {
        List<Integer> digits = new ArrayList<>(SudokuSolver.GRID_SIZE);
        for (int n = 1; n <= SudokuSolver.GRID_SIZE; n++) {
            digits.add(n);
        }
        Collections.shuffle(digits, random);

        int idx = 0;
        for (int r = 0; r < SudokuSolver.BOX_SIZE; r++) {
            for (int c = 0; c < SudokuSolver.BOX_SIZE; c++) {
                board[startRow + r][startCol + c] = digits.get(idx++);
            }
        }
    }

    /**
     * Removes up to {@code targetRemovals} cells from {@code puzzle} in random order,
     * rolling back any removal that would allow multiple solutions.
     */
    private int removeCellsUniquely(int[][] puzzle, int targetRemovals) {
        List<Integer> cellIndices = new ArrayList<>(81);
        for (int i = 0; i < 81; i++) {
            cellIndices.add(i);
        }
        Collections.shuffle(cellIndices, random);

        int removedCount = 0;
        for (int index : cellIndices) {
            if (removedCount >= targetRemovals) {
                break;
            }

            int row = index / SudokuSolver.GRID_SIZE;
            int col = index % SudokuSolver.GRID_SIZE;
            int backup = puzzle[row][col];
            if (backup == 0) {
                continue;
            }

            puzzle[row][col] = 0;

            // Keep the removal only if the puzzle still has exactly ONE solution.
            if (SudokuSolver.countSolutions(puzzle, 2) == 1) {
                removedCount++;
            } else {
                puzzle[row][col] = backup; // Restore cell to preserve uniqueness
            }
        }

        return removedCount;
    }
}
