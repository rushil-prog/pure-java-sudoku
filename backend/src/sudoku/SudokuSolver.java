package sudoku;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * SudokuSolver implements the core rules of Sudoku and a recursive
 * backtracking algorithm to solve boards, validate moves, and verify
 * that a generated puzzle has exactly one unique solution.
 *
 * <p>How Backtracking Works (Viva Explanation):
 * 1. Find the next empty cell (value 0). If none exists, the board is solved!
 * 2. Try placing digits 1 through 9 in that cell.
 * 3. Before placing a digit, check the three Sudoku constraints:
 *    - Not already present in the same row
 *    - Not already present in the same column
 *    - Not already present in the same 3x3 box
 * 4. If valid, place the digit and recursively try to solve the rest of the board.
 * 5. If the recursive call hits a dead end, reset the cell to 0 ("backtrack")
 *    and try the next candidate digit.
 */
public class SudokuSolver {

    public static final int GRID_SIZE = 9;
    public static final int BOX_SIZE = 3;

    /**
     * Checks whether placing {@code num} at ({@code row}, {@code col})
     * satisfies all three Sudoku rules (row, column, and 3x3 box).
     */
    public static boolean isSafe(int[][] board, int row, int col, int num) {
        // 1. Check row and column in a single pass
        for (int i = 0; i < GRID_SIZE; i++) {
            if (board[row][i] == num || board[i][col] == num) {
                return false;
            }
        }

        // 2. Check the 3x3 subgrid (box) containing (row, col)
        int boxStartRow = (row / BOX_SIZE) * BOX_SIZE;
        int boxStartCol = (col / BOX_SIZE) * BOX_SIZE;
        for (int r = boxStartRow; r < boxStartRow + BOX_SIZE; r++) {
            for (int c = boxStartCol; c < boxStartCol + BOX_SIZE; c++) {
                if (board[r][c] == num) {
                    return false;
                }
            }
        }

        return true;
    }

    /**
     * Solves the given 9x9 board in-place using deterministic backtracking (1..9).
     *
     * @param board 9x9 grid where 0 represents an empty cell
     * @return {@code true} if a valid solution was found, {@code false} otherwise
     */
    public static boolean solve(int[][] board) {
        return solveInternal(board, null);
    }

    /**
     * Fills an empty (or partially filled) 9x9 board in-place using randomized
     * candidate order. Used by {@link SudokuGenerator} to create a fresh
     * complete Sudoku solution every game.
     */
    public static boolean solveRandomized(int[][] board, Random random) {
        return solveInternal(board, random);
    }

    /**
     * Core recursive backtracking routine.
     * Uses the Minimum Remaining Values (MRV) heuristic—picking the empty cell
     * with the fewest legal digits first—so even hard puzzles solve in < 1 ms.
     */
    private static boolean solveInternal(int[][] board, Random random) {
        int[] bestCell = findBestEmptyCell(board);
        if (bestCell == null) {
            return true; // Base case: every cell is filled validly!
        }

        int row = bestCell[0];
        int col = bestCell[1];

        List<Integer> candidates = new ArrayList<>(GRID_SIZE);
        for (int num = 1; num <= GRID_SIZE; num++) {
            candidates.add(num);
        }
        if (random != null) {
            Collections.shuffle(candidates, random);
        }

        for (int num : candidates) {
            if (isSafe(board, row, col, num)) {
                board[row][col] = num; // Choose

                if (solveInternal(board, random)) { // Explore
                    return true;
                }

                board[row][col] = 0; // Un-choose (Backtrack)
            }
        }

        return false; // Trigger backtracking in the caller
    }

    /**
     * Counts the number of valid solutions for the given board, stopping early
     * once {@code limit} solutions are found.
     * Passing {@code limit = 2} lets the generator verify whether a puzzle has
     * a unique solution (count == 1).
     */
    public static int countSolutions(int[][] board, int limit) {
        int[][] copy = copyBoard(board);
        return countSolutionsInternal(copy, limit);
    }

    private static int countSolutionsInternal(int[][] board, int limit) {
        int[] bestCell = findBestEmptyCell(board);
        if (bestCell == null) {
            return 1; // Found one complete solution
        }

        int row = bestCell[0];
        int col = bestCell[1];
        int count = 0;

        for (int num = 1; num <= GRID_SIZE; num++) {
            if (isSafe(board, row, col, num)) {
                board[row][col] = num;
                count += countSolutionsInternal(board, limit - count);
                board[row][col] = 0;

                if (count >= limit) {
                    return count; // Early exit: already reached limit
                }
            }
        }

        return count;
    }

    /**
     * Finds the empty cell (0) with the fewest valid candidate digits (MRV heuristic).
     * Returns {@code null} if the board has no empty cells left.
     */
    private static int[] findBestEmptyCell(int[][] board) {
        int bestRow = -1;
        int bestCol = -1;
        int minCandidates = GRID_SIZE + 1;

        for (int r = 0; r < GRID_SIZE; r++) {
            for (int c = 0; c < GRID_SIZE; c++) {
                if (board[r][c] == 0) {
                    int candidateCount = 0;
                    for (int num = 1; num <= GRID_SIZE; num++) {
                        if (isSafe(board, r, c, num)) {
                            candidateCount++;
                        }
                    }
                    if (candidateCount < minCandidates) {
                        minCandidates = candidateCount;
                        bestRow = r;
                        bestCol = c;
                        if (minCandidates <= 1) {
                            return new int[]{bestRow, bestCol};
                        }
                    }
                }
            }
        }

        return bestRow == -1 ? null : new int[]{bestRow, bestCol};
    }

    /**
     * Scans the board and returns all cell coordinates {@code [row, col]}
     * that currently conflict with another cell in the same row, column, or 3x3 box.
     */
    public static List<int[]> findConflicts(int[][] board) {
        List<int[]> conflicts = new ArrayList<>();

        for (int r = 0; r < GRID_SIZE; r++) {
            for (int c = 0; c < GRID_SIZE; c++) {
                int val = board[r][c];
                if (val < 1 || val > GRID_SIZE) {
                    continue; // Ignore empty cells (0)
                }

                if (hasDuplicateInUnit(board, r, c, val)) {
                    conflicts.add(new int[]{r, c});
                }
            }
        }

        return conflicts;
    }

    private static boolean hasDuplicateInUnit(int[][] board, int row, int col, int val) {
        // Check row and column
        for (int i = 0; i < GRID_SIZE; i++) {
            if (i != col && board[row][i] == val) {
                return true;
            }
            if (i != row && board[i][col] == val) {
                return true;
            }
        }

        // Check 3x3 box
        int boxStartRow = (row / BOX_SIZE) * BOX_SIZE;
        int boxStartCol = (col / BOX_SIZE) * BOX_SIZE;
        for (int r = boxStartRow; r < boxStartRow + BOX_SIZE; r++) {
            for (int c = boxStartCol; c < boxStartCol + BOX_SIZE; c++) {
                if ((r != row || c != col) && board[r][c] == val) {
                    return true;
                }
            }
        }

        return false;
    }

    /**
     * Checks whether the board is completely filled (no zeros) and has zero rule conflicts.
     */
    public static boolean isCompletelySolved(int[][] board) {
        for (int r = 0; r < GRID_SIZE; r++) {
            for (int c = 0; c < GRID_SIZE; c++) {
                if (board[r][c] < 1 || board[r][c] > GRID_SIZE) {
                    return false;
                }
            }
        }
        return findConflicts(board).isEmpty();
    }

    /**
     * Creates an independent deep copy of a 9x9 board.
     */
    public static int[][] copyBoard(int[][] source) {
        int[][] copy = new int[GRID_SIZE][GRID_SIZE];
        for (int r = 0; r < GRID_SIZE; r++) {
            System.arraycopy(source[r], 0, copy[r], 0, GRID_SIZE);
        }
        return copy;
    }
}
