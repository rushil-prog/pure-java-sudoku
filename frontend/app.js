/**
 * Sudoku Frontend Controller (Vanilla JS)
 * Communicates with the pure-Java HTTP server on the same origin (/api/*).
 */

(() => {
  'use strict';

  // ---- Application State ----
  const state = {
    gameId: null,
    difficulty: 'easy',
    initialBoard: createEmptyBoard(),
    board: createEmptyBoard(),
    hintedCells: new Set(),   // "r,c" keys filled via Java Hint API
    conflictCells: new Set(), // "r,c" keys reported by Java Validate API
    selected: { row: -1, col: -1 },
    history: [],              // Undo stack: [{ row, col, prevVal, newVal }]
    hintsUsed: 0,
    elapsedSeconds: 0,
    timerId: null,
    isPaused: false,
    isWon: false,
    isLoading: false,
    bestTimes: { easy: null, medium: null, hard: null },
  };

  // ---- Cached DOM Elements ----
  const el = {
    board: document.getElementById('sudokuBoard'),
    diffButtons: document.querySelectorAll('.diff-pill'),
    newGameBtn: document.getElementById('newGameBtn'),
    timerPauseBtn: document.getElementById('timerPauseBtn'),
    timerPauseIcon: document.getElementById('timerPauseIcon'),
    timerDisplay: document.getElementById('timerDisplay'),
    bestTimeDisplay: document.getElementById('bestTimeDisplay'),
    statusBadge: document.getElementById('statusBadge'),
    statusText: document.getElementById('statusText'),
    pauseOverlay: document.getElementById('pauseOverlay'),
    loadingOverlay: document.getElementById('loadingOverlay'),
    resumeBtn: document.getElementById('resumeBtn'),
    hintBtn: document.getElementById('hintBtn'),
    hintCountBadge: document.getElementById('hintCountBadge'),
    eraseBtn: document.getElementById('eraseBtn'),
    undoBtn: document.getElementById('undoBtn'),
    pauseBtn: document.getElementById('pauseBtn'),
    pauseBtnSvg: document.getElementById('pauseBtnSvg'),
    pauseBtnLabel: document.getElementById('pauseBtnLabel'),
    numpadKeys: document.querySelectorAll('.num-key'),
    progressLabel: document.getElementById('progressLabel'),
    recordEasy: document.getElementById('recordEasy'),
    recordMedium: document.getElementById('recordMedium'),
    recordHard: document.getElementById('recordHard'),
    recordChips: document.querySelectorAll('.record-chip'),
    howToPlayBtn: document.getElementById('howToPlayBtn'),
    quickGuideLink: document.getElementById('quickGuideLink'),
    howToPlayModal: document.getElementById('howToPlayModal'),
    winModal: document.getElementById('winModal'),
    confettiLayer: document.getElementById('confettiLayer'),
    newBestBadge: document.getElementById('newBestBadge'),
    winSubtitle: document.getElementById('winSubtitle'),
    winTime: document.getElementById('winTime'),
    winDifficulty: document.getElementById('winDifficulty'),
    winHints: document.getElementById('winHints'),
    winBest: document.getElementById('winBest'),
    playAgainBtn: document.getElementById('playAgainBtn'),
    toast: document.getElementById('toast'),
  };

  let cellElements = [];
  let toastTimeout = null;
  let validateRequestSeq = 0;

  // ---- Initialization ----
  function init() {
    buildBoardGrid();
    bindEvents();
    loadBestTimes().finally(() => {
      startNewGame(state.difficulty);
    });
  }

  function createEmptyBoard() {
    return Array.from({ length: 9 }, () => Array(9).fill(0));
  }

  function cloneBoard(grid) {
    return grid.map((row) => row.slice());
  }

  function cellKey(r, c) {
    return `${r},${c}`;
  }

  function formatTime(totalSeconds) {
    if (totalSeconds === null || totalSeconds === undefined || Number.isNaN(totalSeconds)) {
      return '--:--';
    }
    const mins = Math.floor(totalSeconds / 60);
    const secs = totalSeconds % 60;
    return `${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`;
  }

  function capitalize(word) {
    return word ? word.charAt(0).toUpperCase() + word.slice(1) : '';
  }

  // ---- Build 81 Interactive Cells ----
  function buildBoardGrid() {
    el.board.innerHTML = '';
    cellElements = Array.from({ length: 9 }, () => Array(9));

    for (let r = 0; r < 9; r++) {
      for (let c = 0; c < 9; c++) {
        const btn = document.createElement('button');
        btn.type = 'button';
        btn.className = 'cell';
        btn.dataset.row = String(r);
        btn.dataset.col = String(c);
        btn.setAttribute('role', 'gridcell');
        btn.setAttribute('aria-label', `Row ${r + 1}, Column ${c + 1}`);
        btn.addEventListener('click', () => selectCell(r, c));
        el.board.appendChild(btn);
        cellElements[r][c] = btn;
      }
    }
  }

  // ---- Event Wiring ----
  function bindEvents() {
    // Difficulty pills
    el.diffButtons.forEach((btn) => {
      btn.addEventListener('click', () => {
        const nextDiff = btn.dataset.difficulty;
        if (nextDiff === state.difficulty && state.gameId) {
          return;
        }
        state.difficulty = nextDiff;
        updateDifficultyPills();
        startNewGame(nextDiff);
      });
    });

    // Primary game controls
    el.newGameBtn.addEventListener('click', () => startNewGame(state.difficulty));
    el.timerPauseBtn.addEventListener('click', togglePause);
    el.pauseBtn.addEventListener('click', togglePause);
    el.resumeBtn.addEventListener('click', () => setPaused(false));
    el.hintBtn.addEventListener('click', requestHint);
    el.eraseBtn.addEventListener('click', () => applyValueToSelected(0));
    el.undoBtn.addEventListener('click', undoLastMove);

    // Tactile Number Pad
    el.numpadKeys.forEach((key) => {
      key.addEventListener('click', () => {
        const val = Number(key.dataset.num);
        applyValueToSelected(val);
      });
    });

    // Modals
    el.howToPlayBtn.addEventListener('click', () => openModal(el.howToPlayModal));
    el.quickGuideLink.addEventListener('click', () => openModal(el.howToPlayModal));
    el.playAgainBtn.addEventListener('click', () => {
      closeModal(el.winModal);
      startNewGame(state.difficulty);
    });

    document.querySelectorAll('[data-close-modal]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const target = document.getElementById(btn.dataset.closeModal);
        if (target) closeModal(target);
      });
    });

    [el.howToPlayModal, el.winModal].forEach((modal) => {
      modal.addEventListener('click', (e) => {
        if (e.target === modal) closeModal(modal);
      });
    });

    // Full Keyboard Support
    document.addEventListener('keydown', handleKeyDown);
  }

  function handleKeyDown(e) {
    const anyModalOpen = !el.howToPlayModal.classList.contains('hidden')
      || !el.winModal.classList.contains('hidden');

    if (e.key === 'Escape') {
      if (!el.howToPlayModal.classList.contains('hidden')) {
        closeModal(el.howToPlayModal);
        return;
      }
      if (!el.winModal.classList.contains('hidden')) {
        closeModal(el.winModal);
        return;
      }
      if (state.isPaused) {
        setPaused(false);
      }
      return;
    }

    if (anyModalOpen || state.isLoading) {
      return;
    }

    // Spacebar toggles Pause/Resume
    if (e.code === 'Space') {
      e.preventDefault();
      if (!state.isWon) {
        togglePause();
      }
      return;
    }

    if (state.isPaused || state.isWon) {
      return;
    }

    // Undo shortcut (Ctrl+Z / Cmd+Z)
    if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'z') {
      e.preventDefault();
      undoLastMove();
      return;
    }

    // Arrow key navigation
    if (['ArrowUp', 'ArrowDown', 'ArrowLeft', 'ArrowRight'].includes(e.key)) {
      e.preventDefault();
      let { row, col } = state.selected;
      if (row === -1 || col === -1) {
        selectCell(0, 0);
        return;
      }
      if (e.key === 'ArrowUp') row = (row + 8) % 9;
      if (e.key === 'ArrowDown') row = (row + 1) % 9;
      if (e.key === 'ArrowLeft') col = (col + 8) % 9;
      if (e.key === 'ArrowRight') col = (col + 1) % 9;
      selectCell(row, col);
      return;
    }

    // Number input (1-9)
    if (e.key >= '1' && e.key <= '9') {
      e.preventDefault();
      applyValueToSelected(Number(e.key));
      return;
    }

    // Erase cell
    if (e.key === 'Backspace' || e.key === 'Delete' || e.key === '0') {
      e.preventDefault();
      applyValueToSelected(0);
      return;
    }

    // Hint shortcut
    if (e.key.toLowerCase() === 'h') {
      e.preventDefault();
      requestHint();
    }
  }

  // ---- API Helpers ----
  async function loadBestTimes() {
    try {
      const res = await fetch('/api/best-times');
      if (!res.ok) return;
      const data = await res.json();
      state.bestTimes = {
        easy: data.easy ?? null,
        medium: data.medium ?? null,
        hard: data.hard ?? null,
      };
      renderBestTimes();
    } catch (err) {
      console.error('Failed to load best times:', err);
    }
  }

  async function startNewGame(difficulty) {
    setLoading(true);
    stopTimer();
    setPaused(false);
    closeModal(el.winModal);

    try {
      const res = await fetch(`/api/new-game?difficulty=${encodeURIComponent(difficulty)}`);
      if (!res.ok) {
        throw new Error(`Server returned HTTP ${res.status}`);
      }
      const data = await res.json();

      state.gameId = data.gameId;
      state.difficulty = data.difficulty;
      state.initialBoard = cloneBoard(data.puzzle);
      state.board = cloneBoard(data.puzzle);
      state.hintedCells.clear();
      state.conflictCells.clear();
      state.history = [];
      state.hintsUsed = 0;
      state.elapsedSeconds = 0;
      state.isWon = false;

      if (data.bestTimeSeconds !== undefined) {
        state.bestTimes[data.difficulty] = data.bestTimeSeconds;
      }

      // Auto-select the first empty cell for immediate keyboard play
      state.selected = findFirstEmptyCell(state.board);

      updateDifficultyPills();
      renderBestTimes();
      renderBoard();
      renderControls();
      renderStatus();
      updateTimerDisplay();
      startTimer();
    } catch (err) {
      console.error('Failed to start game:', err);
      showToast('Could not connect to the Java server. Please retry.');
    } finally {
      setLoading(false);
    }
  }

  async function validateBoardWithServer() {
    if (!state.gameId) return;
    const reqSeq = ++validateRequestSeq;
    const prevConflicts = new Set(state.conflictCells);

    try {
      const res = await fetch('/api/validate', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          gameId: state.gameId,
          board: state.board,
        }),
      });
      if (!res.ok || reqSeq !== validateRequestSeq) return;
      const data = await res.json();
      if (reqSeq !== validateRequestSeq) return;

      const nextConflicts = new Set();
      (data.conflicts || []).forEach(([r, c]) => nextConflicts.add(cellKey(r, c)));
      state.conflictCells = nextConflicts;

      renderBoard();
      renderStatus();

      // Trigger subtle conflict shake on newly conflicted cells
      nextConflicts.forEach((key) => {
        if (!prevConflicts.has(key)) {
          const [r, c] = key.split(',').map(Number);
          triggerCellAnimation(r, c, 'anim-shake');
        }
      });

      if (data.solved && !state.isWon) {
        handleVictory();
      }
    } catch (err) {
      console.error('Validation request failed:', err);
    }
  }

  async function requestHint() {
    if (!state.gameId || state.isPaused || state.isWon || state.isLoading) {
      return;
    }

    el.hintBtn.disabled = true;
    try {
      const payload = {
        gameId: state.gameId,
        board: state.board,
      };
      if (state.selected.row >= 0 && state.selected.col >= 0) {
        payload.preferredRow = state.selected.row;
        payload.preferredCol = state.selected.col;
      }

      const res = await fetch('/api/hint', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(payload),
      });
      if (!res.ok) {
        throw new Error(`HTTP ${res.status}`);
      }
      const data = await res.json();

      if (data.row < 0 || data.col < 0) {
        showToast('Every cell is already correct!');
        return;
      }

      const { row, col, value } = data;
      const prevVal = state.board[row][col];

      state.history.push({ row, col, prevVal, newVal: value });
      state.board[row][col] = value;
      state.hintedCells.add(cellKey(row, col));
      state.hintsUsed += 1;
      state.selected = { row, col };

      renderBoard();
      renderControls();
      triggerCellAnimation(row, col, 'anim-hint');
      showToast(`Hint placed ${value} at Row ${row + 1}, Col ${col + 1}`);

      await validateBoardWithServer();
    } catch (err) {
      console.error('Hint request failed:', err);
      showToast('Could not fetch a hint right now.');
    } finally {
      el.hintBtn.disabled = false;
    }
  }

  async function handleVictory() {
    state.isWon = true;
    stopTimer();
    renderStatus();

    const finalSeconds = Math.max(1, state.elapsedSeconds);
    let isNewBest = false;

    try {
      const res = await fetch('/api/best-times', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          difficulty: state.difficulty,
          timeSeconds: finalSeconds,
        }),
      });
      if (res.ok) {
        const data = await res.json();
        isNewBest = Boolean(data.isNewBest);
        if (data.bestTimes) {
          state.bestTimes = {
            easy: data.bestTimes.easy ?? null,
            medium: data.bestTimes.medium ?? null,
            hard: data.bestTimes.hard ?? null,
          };
        } else {
          state.bestTimes[state.difficulty] = data.bestTimeSeconds;
        }
        renderBestTimes();
      }
    } catch (err) {
      console.error('Could not save best time:', err);
    }

    // Populate Victory Modal
    el.winTime.textContent = formatTime(finalSeconds);
    el.winDifficulty.textContent = capitalize(state.difficulty);
    el.winHints.textContent = String(state.hintsUsed);
    el.winBest.textContent = formatTime(state.bestTimes[state.difficulty]);

    if (isNewBest) {
      el.newBestBadge.classList.remove('hidden');
      el.winSubtitle.textContent = `You set a brand-new ${capitalize(state.difficulty)} record!`;
    } else {
      el.newBestBadge.classList.add('hidden');
      el.winSubtitle.textContent = 'Every row, column, and 3×3 box is spotless.';
    }

    launchConfetti();
    openModal(el.winModal);
  }

  // ---- Gameplay Interactions ----
  function findFirstEmptyCell(board) {
    for (let r = 0; r < 9; r++) {
      for (let c = 0; c < 9; c++) {
        if (board[r][c] === 0) return { row: r, col: c };
      }
    }
    return { row: 0, col: 0 };
  }

  function selectCell(row, col) {
    if (state.isPaused) return;
    state.selected = { row, col };
    renderBoard();
  }

  function applyValueToSelected(value) {
    if (state.isPaused || state.isWon || state.isLoading) return;

    const { row, col } = state.selected;
    if (row < 0 || col < 0) {
      showToast('Tap any empty square first');
      return;
    }

    if (state.initialBoard[row][col] !== 0) {
      showToast('Starter clues are locked');
      return;
    }

    const prevVal = state.board[row][col];
    if (prevVal === value) return;

    state.history.push({ row, col, prevVal, newVal: value });
    state.board[row][col] = value;
    state.hintedCells.delete(cellKey(row, col));

    renderBoard();
    renderControls();
    if (value !== 0) {
      triggerCellAnimation(row, col, 'anim-pop');
    }

    validateBoardWithServer();
  }

  function undoLastMove() {
    if (state.isPaused || state.isWon || state.history.length === 0) return;

    const last = state.history.pop();
    state.board[last.row][last.col] = last.prevVal;
    state.hintedCells.delete(cellKey(last.row, last.col));
    state.selected = { row: last.row, col: last.col };

    renderBoard();
    renderControls();
    validateBoardWithServer();
  }

  // ---- Timer & Pause ----
  function startTimer() {
    stopTimer();
    state.timerId = window.setInterval(() => {
      if (!state.isPaused && !state.isWon) {
        state.elapsedSeconds += 1;
        updateTimerDisplay();
      }
    }, 1000);
  }

  function stopTimer() {
    if (state.timerId !== null) {
      clearInterval(state.timerId);
      state.timerId = null;
    }
  }

  function togglePause() {
    if (state.isWon || state.isLoading) return;
    setPaused(!state.isPaused);
  }

  function setPaused(paused) {
    state.isPaused = paused;
    el.pauseOverlay.classList.toggle('hidden', !paused);
    el.board.classList.toggle('is-blurred', paused);
    el.timerPauseBtn.classList.toggle('is-paused', paused);
    el.pauseBtn.classList.toggle('is-active', paused);
    el.pauseBtnLabel.textContent = paused ? 'Resume' : 'Pause';

    const iconMarkup = paused
      ? '<polygon points="6 4 20 12 6 20 6 4" fill="currentColor"></polygon>'
      : '<rect x="6" y="4" width="4" height="16" rx="1.5" fill="currentColor"></rect><rect x="14" y="4" width="4" height="16" rx="1.5" fill="currentColor"></rect>';

    el.timerPauseIcon.innerHTML = `<svg viewBox="0 0 24 24">${iconMarkup}</svg>`;
    el.pauseBtnSvg.innerHTML = iconMarkup;
  }

  function updateTimerDisplay() {
    el.timerDisplay.textContent = formatTime(state.elapsedSeconds);
  }

  // ---- Rendering ----
  function updateDifficultyPills() {
    el.diffButtons.forEach((btn) => {
      const isActive = btn.dataset.difficulty === state.difficulty;
      btn.classList.toggle('active', isActive);
      btn.setAttribute('aria-selected', String(isActive));
    });

    el.recordChips.forEach((chip) => {
      chip.classList.toggle('is-current', chip.dataset.recordDiff === state.difficulty);
    });
  }

  function renderBestTimes() {
    const activeBest = state.bestTimes[state.difficulty];
    el.bestTimeDisplay.textContent = formatTime(activeBest);
    el.recordEasy.textContent = formatTime(state.bestTimes.easy);
    el.recordMedium.textContent = formatTime(state.bestTimes.medium);
    el.recordHard.textContent = formatTime(state.bestTimes.hard);
  }

  function renderBoard() {
    const { row: selR, col: selC } = state.selected;
    const selectedVal = selR >= 0 && selC >= 0 ? state.board[selR][selC] : 0;
    const selBoxR = selR >= 0 ? Math.floor(selR / 3) : -1;
    const selBoxC = selC >= 0 ? Math.floor(selC / 3) : -1;

    for (let r = 0; r < 9; r++) {
      for (let c = 0; c < 9; c++) {
        const cell = cellElements[r][c];
        const val = state.board[r][c];
        const isFixed = state.initialBoard[r][c] !== 0;
        const key = cellKey(r, c);

        cell.textContent = val === 0 ? '' : String(val);

        cell.classList.toggle('is-fixed', isFixed);
        cell.classList.toggle('is-user', !isFixed && val !== 0 && !state.hintedCells.has(key));
        cell.classList.toggle('is-hinted', !isFixed && state.hintedCells.has(key));

        const isSelected = r === selR && c === selC;
        const isPeer = !isSelected && selR >= 0 && (
          r === selR ||
          c === selC ||
          (Math.floor(r / 3) === selBoxR && Math.floor(c / 3) === selBoxC)
        );
        const isSameNum = !isSelected && selectedVal !== 0 && val === selectedVal;
        const isConflict = state.conflictCells.has(key);

        cell.classList.toggle('is-selected', isSelected);
        cell.classList.toggle('is-peer', isPeer);
        cell.classList.toggle('is-same-num', isSameNum);
        cell.classList.toggle('is-conflict', isConflict);

        const stateDesc = val === 0 ? 'empty' : `value ${val}${isFixed ? ', fixed clue' : ''}`;
        cell.setAttribute('aria-label', `Row ${r + 1}, Column ${c + 1}, ${stateDesc}`);
      }
    }
  }

  function renderControls() {
    el.hintCountBadge.textContent = String(state.hintsUsed);
    el.undoBtn.disabled = state.history.length === 0 || state.isWon;

    // Count filled cells and remaining count for each digit 1..9
    const digitCounts = Array(10).fill(0);
    let filledTotal = 0;

    for (let r = 0; r < 9; r++) {
      for (let c = 0; c < 9; c++) {
        const v = state.board[r][c];
        if (v >= 1 && v <= 9) {
          digitCounts[v] += 1;
          filledTotal += 1;
        }
      }
    }

    el.progressLabel.textContent = `${filledTotal} / 81 filled`;

    for (let d = 1; d <= 9; d++) {
      const remaining = Math.max(0, 9 - digitCounts[d]);
      const leftEl = document.querySelector(`[data-left="${d}"]`);
      const keyBtn = document.querySelector(`.num-key[data-num="${d}"]`);
      if (leftEl) {
        leftEl.textContent = remaining === 0 ? 'done' : `${remaining} left`;
      }
      if (keyBtn) {
        keyBtn.classList.toggle('is-complete', remaining === 0);
      }
    }
  }

  function renderStatus() {
    const conflictCount = state.conflictCells.size;
    if (state.isWon) {
      el.statusBadge.className = 'status-pill status-ok';
      el.statusText.textContent = 'Solved!';
    } else if (conflictCount > 0) {
      el.statusBadge.className = 'status-pill status-error';
      el.statusText.textContent = `${conflictCount} conflict${conflictCount === 1 ? '' : 's'}`;
    } else {
      el.statusBadge.className = 'status-pill status-ok';
      el.statusText.textContent = 'Clean board';
    }
  }

  function triggerCellAnimation(r, c, animClass) {
    const cell = cellElements[r]?.[c];
    if (!cell) return;
    cell.classList.remove(animClass);
    // Force reflow so rapid repeated animations replay smoothly
    void cell.offsetWidth;
    cell.classList.add(animClass);
    window.setTimeout(() => cell.classList.remove(animClass), 600);
  }

  function setLoading(loading) {
    state.isLoading = loading;
    el.loadingOverlay.classList.toggle('hidden', !loading);
  }

  // ---- Modals, Toast & Confetti ----
  function openModal(modalEl) {
    modalEl.classList.remove('hidden');
  }

  function closeModal(modalEl) {
    modalEl.classList.add('hidden');
  }

  function showToast(message) {
    el.toast.textContent = message;
    el.toast.classList.remove('hidden');
    if (toastTimeout) clearTimeout(toastTimeout);
    toastTimeout = window.setTimeout(() => {
      el.toast.classList.add('hidden');
    }, 2400);
  }

  function launchConfetti() {
    el.confettiLayer.innerHTML = '';
    const colors = ['#00b3a4', '#f59e0b', '#f43f5e', '#4f46e5', '#10b981', '#fb923c'];
    const count = 56;

    for (let i = 0; i < count; i++) {
      const piece = document.createElement('span');
      piece.className = 'confetti-piece';
      piece.style.left = `${Math.random() * 100}%`;
      piece.style.backgroundColor = colors[i % colors.length];
      piece.style.animationDelay = `${Math.random() * 0.65}s`;
      piece.style.animationDuration = `${2.0 + Math.random() * 1.1}s`;
      piece.style.transform = `rotate(${Math.random() * 360}deg)`;
      el.confettiLayer.appendChild(piece);
    }

    window.setTimeout(() => {
      el.confettiLayer.innerHTML = '';
    }, 3500);
  }

  // Boot the application
  init();
})();
