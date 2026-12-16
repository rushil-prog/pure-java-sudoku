package sudoku;

/**
 * GameSession represents a single active Sudoku game stored in server memory.
 * Storing the solution on the server lets the Java backend provide accurate
 * hints and verify completed boards without ever exposing the solution to the browser.
 */
public class GameSession {

    private final String gameId;
    private final String difficulty;
    private final int[][] initialPuzzle;
    private final int[][] solution;
    private final long createdAtMillis;

    public GameSession(String gameId, String difficulty, int[][] initialPuzzle, int[][] solution) {
        this.gameId = gameId;
        this.difficulty = difficulty;
        this.initialPuzzle = SudokuSolver.copyBoard(initialPuzzle);
        this.solution = SudokuSolver.copyBoard(solution);
        this.createdAtMillis = System.currentTimeMillis();
    }

    public String getGameId() {
        return gameId;
    }

    public String getDifficulty() {
        return difficulty;
    }

    public int[][] getInitialPuzzle() {
        return SudokuSolver.copyBoard(initialPuzzle);
    }

    public int[][] getSolution() {
        return SudokuSolver.copyBoard(solution);
    }

    public long getCreatedAtMillis() {
        return createdAtMillis;
    }
}
