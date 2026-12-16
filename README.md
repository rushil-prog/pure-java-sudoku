# Sudoku — Pure-Java Full-Stack Web App

A modern, tactile Sudoku web application powered by a **100% standard-library Java (JDK 17+)** backend (`com.sun.net.httpserver.HttpServer`) and a crisp HTML5/CSS3/Vanilla JS frontend served from the same Java server on `http://localhost:8080`.

No Spring Boot, no Node.js, no external libraries, and no database setup required.

---

## Quick Start (Compile & Run)

Make sure **JDK 17+** is installed (`java -version`). From the project root (`sudoku-app/`):

### One-Line Compile
```bash
javac -d backend/out backend/src/sudoku/*.java
```

### One-Line Run
```bash
java -cp backend/out sudoku.Main
```

Then open **http://localhost:8080** in your browser.  
*(Optional: pass a custom port, e.g. `java -cp backend/out sudoku.Main 9090`.)*

---

## Project Structure

```text
sudoku-app/
├── README.md
├── best_times.json                     # Created automatically when a personal best is saved
├── backend/
│   ├── src/sudoku/
│   │   ├── Main.java                   # Starts Java HttpServer on port 8080
│   │   ├── SudokuSolver.java           # Backtracking solver, rule checker & uniqueness counter
│   │   ├── SudokuGenerator.java        # Builds valid puzzles for Easy, Medium, and Hard
│   │   ├── GameSession.java            # Holds an active game's puzzle & verified solution
│   │   ├── BestTimeStore.java          # Reads/writes best_times.json on disk
│   │   ├── JsonHelper.java             # Zero-dependency JSON serializer & parser
│   │   └── GameHandler.java            # REST API routes (/api/*) + static file server
│   └── out/                            # Compiled .class files (created by javac)
└── frontend/
    ├── index.html                      # App layout, How to Play guide & Victory modal
    ├── styles.css                      # Flat-modern tactile UI, animations & responsive grid
    └── app.js                          # Board state, keyboard controls, timer & fetch API calls
```

---

## Plain-English Backend Walkthrough (For Presentations & Vivas)

| Java Class | What It Does |
| :--- | :--- |
| **`Main.java`** | Starts Java's built-in `HttpServer` on port `8080` with an 8-thread pool. It creates the generator, best-time store, and HTTP handler so one server serves both `/api/*` and `frontend/*` (eliminating CORS issues). |
| **`SudokuSolver.java`** | Implements the 3 Sudoku rules (`isSafe` checks row, column, and 3×3 box) and recursive **backtracking**: pick the empty cell with the fewest legal options (MRV heuristic), try digits `1–9`, recurse, and undo (`board[r][c] = 0`) if a dead end is reached. Also provides `countSolutions` (to confirm unique solvability) and `findConflicts` (to flag duplicates). |
| **`SudokuGenerator.java`** | Generates a new puzzle in two phases: **(1)** fills the three independent diagonal 3×3 boxes randomly and runs randomized backtracking to produce a complete valid 9×9 grid; **(2)** removes cells in random order (**Easy:** 36 removed, **Medium:** 46 removed, **Hard:** 55 removed), rolling back any removal that would allow more than one solution. |
| **`GameSession.java`** | Simple data class that stores one active game (`gameId`, `difficulty`, starter puzzle, and complete solution) in server memory so the browser never sees the answers. |
| **`BestTimeStore.java`** | Persists personal best completion times (in seconds) per difficulty in `best_times.json`. Methods are `synchronized` for thread safety and only overwrite a record when the new time is strictly faster. |
| **`JsonHelper.java`** | Lightweight utility for converting 9×9 boards, conflict coordinate lists, and best-time records to/from JSON using only standard Java (`StringBuilder` + regex) so zero external JARs are needed. |
| **`GameHandler.java`** | Routes HTTP requests to the four REST API endpoints below, or safely serves static files from `frontend/` with path-traversal protection. |

---

## REST API Reference

| Method & Endpoint | Request Body / Query | Response |
| :--- | :--- | :--- |
| `GET /api/new-game?difficulty=easy\|medium\|hard` | Query param `difficulty` | `{ "gameId": "...", "difficulty": "medium", "puzzle": [[...]], "bestTimeSeconds": 245 }` |
| `POST /api/validate` | `{ "gameId": "...", "board": [[...]] }` | `{ "valid": true, "conflicts": [[r,c], ...], "solved": false }` |
| `POST /api/hint` | `{ "gameId": "...", "board": [[...]], "preferredRow": 0, "preferredCol": 2 }` | `{ "row": 0, "col": 2, "value": 7 }` |
| `GET /api/best-times` | — | `{ "easy": 142, "medium": 245, "hard": null }` |
| `POST /api/best-times` | `{ "difficulty": "easy", "timeSeconds": 118 }` | `{ "difficulty": "easy", "bestTimeSeconds": 118, "isNewBest": true, "bestTimes": {...} }` |
