import {api} from "./api.js";
import {notice} from "./navigation.js";
import {initShowtimeManager} from "./showtime-manage.js";

const tabButtons = document.querySelectorAll("[data-admin-tab]");
const panels = {
    movies: document.querySelector("#panel-movies"),
    rooms: document.querySelector("#panel-rooms"),
    showtimes: document.querySelector("#panel-showtimes")
};
const showtimeManager = initShowtimeManager(panels.showtimes);

/* Movie management elements */
const movieSearchForm = document.querySelector("#admin-movie-filter");
const movieSearchInput = document.querySelector("#admin-movie-search");
const movieStatusSelect = document.querySelector("#admin-movie-status");
const movieTableBody = document.querySelector("#admin-movie-rows");
const movieEmpty = document.querySelector("#admin-movie-empty");
const moviePagerInfo = document.querySelector("#admin-movie-page-info");
const moviePrev = document.querySelector("#admin-movie-prev");
const movieNext = document.querySelector("#admin-movie-next");

const movieForm = document.querySelector("#movie-form");
const movieFormHeading = document.querySelector("#movie-form-title");
const movieCancelEditBtn = document.querySelector("#movie-cancel-edit");
const genreChecklist = document.querySelector("#movie-genre-checklist");

/* Room & seat management elements */
const roomForm = document.querySelector("#room-form");
const roomListEl = document.querySelector("#room-list");
const roomEmptyEl = document.querySelector("#room-empty");
const seatPanelTitle = document.querySelector("#seat-panel-title");
const seatMapEl = document.querySelector("#seat-map");
const seatEmptyEl = document.querySelector("#seat-empty");
const seatForm = document.querySelector("#seat-form");

const state = {
    genres: [],
    moviesPage: 0,
    moviesSize: 10,
    moviesTotalPages: 0,
    moviesSearch: "",
    moviesStatus: "",
    editingMovieId: null,
    rooms: [],
    selectedRoomId: null,
    loadingRoomId: null,
    loadedRoomId: null,
    seatRequestSeq: 0,
    submittingSeats: false
};

function mapError(error) {
    const messages = {
        MOVIE_NOT_FOUND: "Không tìm thấy phim.",
        ROOM_NOT_FOUND: "Không tìm thấy phòng chiếu.",
        ROOM_CODE_ALREADY_EXISTS: "Mã phòng chiếu đã tồn tại.",
        SEAT_CODE_ALREADY_EXISTS: "Một hoặc nhiều mã ghế đã tồn tại trong phòng này.",
        INVALID_GENRE: "Thể loại đã chọn không hợp lệ.",
        VALIDATION_ERROR: "Vui lòng kiểm tra lại dữ liệu đã nhập."
    };
    return messages[error.code] || error.message || "Không thể hoàn tất thao tác.";
}

/* Tab switching */
for (const btn of tabButtons) {
    btn.addEventListener("click", () => {
        const target = btn.dataset.adminTab;
        for (const b of tabButtons) b.setAttribute("aria-selected", String(b === btn));
        for (const [key, panel] of Object.entries(panels)) {
            if (panel) panel.hidden = key !== target;
        }
        if (target === "rooms" && state.rooms.length === 0) loadRooms();
        if (target === "showtimes") showtimeManager?.refreshAll();
    });
}

/* ---------- Genres & Movies ---------- */
function renderGenreCheckboxes(selectedNames = []) {
    genreChecklist.replaceChildren();
    const selectedSet = new Set(selectedNames);
    for (const genre of state.genres) {
        const label = document.createElement("label");
        const checkbox = document.createElement("input");
        checkbox.type = "checkbox";
        checkbox.name = "genreIds";
        checkbox.value = String(genre.genreId);
        checkbox.checked = selectedSet.has(genre.genreName);
        const text = document.createElement("span");
        text.textContent = genre.genreName;
        label.append(checkbox, text);
        genreChecklist.append(label);
    }
}

function resetMovieForm() {
    state.editingMovieId = null;
    movieForm.reset();
    movieFormHeading.textContent = "Thêm phim mới";
    movieCancelEditBtn.hidden = true;
    renderGenreCheckboxes([]);
}

function populateMovieForm(movie) {
    state.editingMovieId = movie.movieId;
    movieFormHeading.textContent = `Cập nhật phim #${movie.movieId}`;
    movieForm.elements.title.value = movie.title;
    movieForm.elements.durationMinutes.value = String(movie.durationMinutes);
    movieForm.elements.releaseDate.value = movie.releaseDate || "";
    renderGenreCheckboxes(movie.genres);
    movieCancelEditBtn.hidden = false;
    movieForm.scrollIntoView({behavior: "smooth", block: "nearest"});
}

async function toggleMovieStatus(movie) {
    const nextStatus = movie.status === "ACTIVE" ? "INACTIVE" : "ACTIVE";
    notice("");
    try {
        await api(`/api/movies/${movie.movieId}/status`, {
            method: "PATCH",
            body: {status: nextStatus}
        });
        notice(`Đã cập nhật trạng thái phim "${movie.title}" thành ${nextStatus}.`, true);
        await loadMovies();
    } catch (error) {
        notice(mapError(error));
    }
}

function renderMoviesTable(pageData) {
    movieTableBody.replaceChildren();
    state.moviesTotalPages = pageData.totalPages;
    if (!pageData.items.length) {
        movieEmpty.textContent = "Không có phim nào khớp bộ lọc.";
        movieEmpty.hidden = false;
    } else {
        movieEmpty.hidden = true;
        for (const movie of pageData.items) {
            const tr = document.createElement("tr");

            const tdTitle = document.createElement("td");
            const strong = document.createElement("strong");
            strong.textContent = movie.title;
            const chips = document.createElement("div");
            chips.className = "chip-row";
            for (const g of movie.genres) {
                const chip = document.createElement("span");
                chip.className = "genre-chip";
                chip.textContent = g;
                chips.append(chip);
            }
            tdTitle.append(strong, chips);

            const tdDur = document.createElement("td");
            tdDur.textContent = `${movie.durationMinutes} phút`;

            const tdDate = document.createElement("td");
            tdDate.textContent = movie.releaseDate || "—";

            const tdStatus = document.createElement("td");
            const badge = document.createElement("span");
            badge.className = `status-badge ${movie.status === "ACTIVE" ? "active" : "inactive"}`;
            badge.textContent = movie.status;
            tdStatus.append(badge);

            const tdActions = document.createElement("td");
            const actions = document.createElement("div");
            actions.className = "row-actions";

            const editBtn = document.createElement("button");
            editBtn.type = "button";
            editBtn.className = "btn btn-outline-light btn-sm-cb";
            editBtn.textContent = "Sửa";
            editBtn.onclick = () => populateMovieForm(movie);

            const statusBtn = document.createElement("button");
            statusBtn.type = "button";
            statusBtn.className = "btn btn-outline-light btn-sm-cb";
            statusBtn.textContent = movie.status === "ACTIVE" ? "Ngừng" : "Kích hoạt";
            statusBtn.onclick = () => toggleMovieStatus(movie);

            actions.append(editBtn, statusBtn);
            tdActions.append(actions);

            tr.append(tdTitle, tdDur, tdDate, tdStatus, tdActions);
            movieTableBody.append(tr);
        }
    }

    moviePagerInfo.textContent = pageData.totalElements === 0
        ? "0 phim"
        : `Trang ${pageData.page + 1} / ${Math.max(1, pageData.totalPages)} (${pageData.totalElements} phim)`;
    moviePrev.disabled = pageData.page <= 0;
    movieNext.disabled = pageData.page + 1 >= pageData.totalPages;
}

async function loadMovies() {
    movieEmpty.textContent = "Đang tải danh sách phim...";
    movieEmpty.hidden = false;
    movieTableBody.replaceChildren();
    const qs = new URLSearchParams({
        page: String(state.moviesPage),
        size: String(state.moviesSize)
    });
    if (state.moviesSearch) qs.set("search", state.moviesSearch);
    if (state.moviesStatus) qs.set("status", state.moviesStatus);
    try {
        const data = await api(`/api/movies?${qs.toString()}`);
        renderMoviesTable(data);
    } catch (error) {
        movieEmpty.textContent = "Không thể tải danh sách phim.";
        notice(mapError(error));
    }
}

async function loadGenres() {
    try {
        state.genres = await api("/api/genres");
        renderGenreCheckboxes([]);
    } catch (error) {
        notice(mapError(error));
    }
}

movieForm?.addEventListener("submit", async event => {
    event.preventDefault();
    const submit = movieForm.querySelector("[type=submit]");
    const title = movieForm.elements.title.value.trim();
    const durationMinutes = Number(movieForm.elements.durationMinutes.value);
    const releaseDate = movieForm.elements.releaseDate.value || null;
    const genreIds = Array.from(movieForm.querySelectorAll("input[name=genreIds]:checked"))
        .map(el => Number(el.value));

    if (!title) return notice("Vui lòng nhập tên phim.");
    if (!Number.isInteger(durationMinutes) || durationMinutes <= 0) {
        return notice("Thời lượng phim phải là số nguyên dương.");
    }
    if (!genreIds.length) return notice("Vui lòng chọn ít nhất một thể loại.");

    submit.disabled = true;
    notice("");
    try {
        const body = {title, durationMinutes, releaseDate, genreIds};
        if (state.editingMovieId === null) {
            await api("/api/movies", {method: "POST", body});
            notice(`Đã thêm phim "${title}".`, true);
        } else {
            await api(`/api/movies/${state.editingMovieId}`, {method: "PUT", body});
            notice(`Đã cập nhật phim "${title}".`, true);
        }
        resetMovieForm();
        await loadMovies();
    } catch (error) {
        notice(mapError(error));
    } finally {
        submit.disabled = false;
    }
});

movieCancelEditBtn?.addEventListener("click", resetMovieForm);
movieSearchForm?.addEventListener("submit", event => {
    event.preventDefault();
    state.moviesSearch = movieSearchInput.value.trim();
    state.moviesStatus = movieStatusSelect.value;
    state.moviesPage = 0;
    loadMovies();
});
moviePrev?.addEventListener("click", () => {
    if (state.moviesPage > 0) { state.moviesPage -= 1; loadMovies(); }
});
movieNext?.addEventListener("click", () => {
    if (state.moviesPage + 1 < state.moviesTotalPages) { state.moviesPage += 1; loadMovies(); }
});

/* ---------- Rooms & Seats ---------- */
function renderRooms() {
    roomListEl.replaceChildren();
    if (!state.rooms.length) {
        roomEmptyEl.textContent = "Chưa có phòng chiếu nào.";
        roomEmptyEl.hidden = false;
        return;
    }
    roomEmptyEl.hidden = true;
    for (const room of state.rooms) {
        const btn = document.createElement("button");
        btn.type = "button";
        btn.className = `room-pill${room.roomId === state.selectedRoomId ? " selected" : ""}`;
        btn.textContent = `${room.roomCode} (${room.seatCount} ghế)`;
        btn.onclick = () => selectRoom(room.roomId);
        roomListEl.append(btn);
    }
}

function renderSeatMap(roomData) {
    seatPanelTitle.textContent = `Sơ đồ ghế · ${roomData.roomCode} (${roomData.seats.length} ghế)`;
    seatMapEl.replaceChildren();
    if (!roomData.seats.length) {
        seatEmptyEl.textContent = "Phòng này chưa có ghế nào. Thêm ghế bằng biểu mẫu bên cạnh.";
        seatEmptyEl.hidden = false;
        return;
    }
    seatEmptyEl.hidden = true;

    const byRow = new Map();
    for (const seat of roomData.seats) {
        const match = /^([A-Za-z]+)/.exec(seat.seatCode);
        const rowKey = match ? match[1].toUpperCase() : "#";
        if (!byRow.has(rowKey)) byRow.set(rowKey, []);
        byRow.get(rowKey).push(seat);
    }

    const screen = document.createElement("div");
    screen.className = "screen-bar";
    screen.textContent = "Màn hình";
    seatMapEl.append(screen);

    const rowsWrap = document.createElement("div");
    rowsWrap.className = "seat-rows";
    for (const [rowKey, seats] of byRow.entries()) {
        const rowEl = document.createElement("div");
        rowEl.className = "seat-row";
        const label = document.createElement("span");
        label.className = "seat-row-label";
        label.textContent = rowKey;
        rowEl.append(label);

        for (const seat of seats) {
            const cell = document.createElement("span");
            const typeClass = seat.seatType === "VIP" ? "seat-vip" : "seat-std";
            const statusClass = seat.status === "ACTIVE" ? "" : " seat-inactive";
            cell.className = `seat-cell ${typeClass}${statusClass}`;
            cell.title = `${seat.seatCode} · ${seat.seatType} · ${seat.status}`;
            cell.textContent = seat.seatCode;
            rowEl.append(cell);
        }
        rowsWrap.append(rowEl);
    }
    seatMapEl.append(rowsWrap);
}

function syncSeatFormState() {
    if (!seatForm) return;
    const submit = seatForm.querySelector("[type=submit]");
    const ready = !state.submittingSeats
        && state.loadingRoomId === null
        && state.selectedRoomId !== null
        && state.loadedRoomId === state.selectedRoomId;
    if (submit) submit.disabled = !ready;
}

async function selectRoom(roomId) {
    const requestId = ++state.seatRequestSeq;
    state.selectedRoomId = roomId;
    state.loadingRoomId = roomId;
    state.loadedRoomId = null;
    renderRooms();
    syncSeatFormState();

    const selected = state.rooms.find(r => r.roomId === roomId);
    seatPanelTitle.textContent = selected
        ? `Sơ đồ ghế · ${selected.roomCode} (đang tải...)`
        : "Đang tải sơ đồ ghế...";
    seatEmptyEl.textContent = "Đang tải sơ đồ ghế...";
    seatEmptyEl.hidden = false;
    seatMapEl.replaceChildren();

    try {
        const data = await api(`/api/rooms/${roomId}/seats`);
        if (requestId !== state.seatRequestSeq || state.selectedRoomId !== roomId) {
            return;
        }
        state.loadingRoomId = null;
        state.loadedRoomId = data.roomId === roomId ? roomId : null;
        if (state.loadedRoomId !== null) {
            renderSeatMap(data);
        } else {
            seatEmptyEl.textContent = "Dữ liệu phòng không khớp với phòng đang chọn.";
            seatEmptyEl.hidden = false;
        }
        syncSeatFormState();
    } catch (error) {
        if (requestId !== state.seatRequestSeq || state.selectedRoomId !== roomId) {
            return;
        }
        state.loadingRoomId = null;
        state.loadedRoomId = null;
        seatPanelTitle.textContent = "Phòng chiếu & Sơ đồ ghế";
        seatEmptyEl.textContent = "Không thể tải sơ đồ ghế.";
        seatEmptyEl.hidden = false;
        syncSeatFormState();
        notice(mapError(error));
    }
}

async function loadRooms() {
    state.loadingRoomId = null;
    state.loadedRoomId = null;
    syncSeatFormState();
    roomEmptyEl.textContent = "Đang tải danh sách phòng chiếu...";
    roomEmptyEl.hidden = false;
    try {
        state.rooms = await api("/api/rooms");
        if (state.rooms.length && !state.rooms.some(r => r.roomId === state.selectedRoomId)) {
            state.selectedRoomId = state.rooms[0].roomId;
        } else if (!state.rooms.length) {
            state.selectedRoomId = null;
        }
        renderRooms();
        if (state.selectedRoomId !== null) {
            await selectRoom(state.selectedRoomId);
        } else {
            seatPanelTitle.textContent = "Phòng chiếu & Sơ đồ ghế";
            seatMapEl.replaceChildren();
            seatEmptyEl.textContent = "Tạo phòng chiếu trước khi thêm ghế.";
            seatEmptyEl.hidden = false;
            syncSeatFormState();
        }
    } catch (error) {
        roomEmptyEl.textContent = "Không thể tải danh sách phòng chiếu.";
        syncSeatFormState();
        notice(mapError(error));
    }
}

roomForm?.addEventListener("submit", async event => {
    event.preventDefault();
    const submit = roomForm.querySelector("[type=submit]");
    const roomCode = roomForm.elements.roomCode.value.trim();
    if (!roomCode) return notice("Vui lòng nhập mã phòng chiếu.");

    submit.disabled = true;
    notice("");
    try {
        const created = await api("/api/rooms", {method: "POST", body: {roomCode}});
        roomForm.reset();
        notice(`Đã tạo phòng chiếu "${created.roomCode}".`, true);
        state.selectedRoomId = created.roomId;
        await loadRooms();
    } catch (error) {
        notice(mapError(error));
    } finally {
        submit.disabled = false;
    }
});

seatForm?.addEventListener("submit", async event => {
    event.preventDefault();
    if (state.submittingSeats || state.loadingRoomId !== null
        || state.selectedRoomId === null || state.loadedRoomId !== state.selectedRoomId) {
        return notice("Vui lòng đợi sơ đồ ghế của phòng đang chọn tải xong trước khi thêm ghế.");
    }
    const targetRoomId = state.loadedRoomId;
    const rawCodes = seatForm.elements.seatCodes.value;
    const seatType = seatForm.elements.seatType.value;
    const codes = rawCodes.split(/[,\s]+/).map(s => s.trim()).filter(Boolean);
    if (!codes.length) return notice("Vui lòng nhập ít nhất một mã ghế (ví dụ: E01, E02).");

    state.submittingSeats = true;
    syncSeatFormState();
    notice("");
    try {
        const res = await api(`/api/rooms/${targetRoomId}/seats`, {
            method: "POST",
            body: {seats: codes.map(seatCode => ({seatCode, seatType}))}
        });
        seatForm.reset();
        notice(`Đã thêm ${res.addedSeats.length} ghế vào ${res.roomCode}.`, true);
        if (state.selectedRoomId === targetRoomId) {
            await loadRooms();
        }
    } catch (error) {
        notice(mapError(error));
    } finally {
        state.submittingSeats = false;
        syncSeatFormState();
    }
});

syncSeatFormState();

if (movieForm) {
    await loadGenres();
    await loadMovies();
}
