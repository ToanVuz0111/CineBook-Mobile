import {api} from "./api.js";
import {notice} from "./navigation.js";

function mapShowtimeError(error) {
    const messages = {
        SHOWTIME_CONFLICT: "Suất chiếu bị trùng lịch, chưa đủ khoảng nghỉ 15 phút, đã bắt đầu, đã hủy hoặc đã có lịch sử bán vé.",
        SHOWTIME_NOT_FOUND: "Không tìm thấy suất chiếu.",
        INVALID_MOVIE: "Phim không tồn tại hoặc đã ngừng hoạt động.",
        INVALID_ROOM: "Phòng chiếu không tồn tại hoặc đã ngừng hoạt động.",
        INVALID_PRICE: "Giá vé STANDARD và VIP phải lớn hơn 0.",
        VALIDATION_ERROR: "Thông tin suất chiếu chưa hợp lệ (thời gian chiếu phải ở tương lai).",
        ACCESS_DENIED: "Bạn không có quyền thực hiện thao tác lịch chiếu này."
    };
    return messages[error.code] || error.message || "Không thể xử lý yêu cầu lịch chiếu.";
}

function formatVnd(amount) {
    return `${Number(amount).toLocaleString("vi-VN")} ₫`;
}

function splitOffsetIso(iso) {
    /* Expects ISO 8601 like 2026-12-20T19:00:00+07:00 */
    const match = /^(\d{4}-\d{2}-\d{2})T(\d{2}:\d{2})/.exec(iso || "");
    if (!match) return {date: "", time: ""};
    return {date: match[1], time: match[2]};
}

function formatRange(startIso, endIso) {
    const s = splitOffsetIso(startIso);
    const e = splitOffsetIso(endIso);
    if (!s.date) return startIso || "";
    return s.date === e.date
        ? `${s.date} · ${s.time} – ${e.time}`
        : `${s.date} ${s.time} – ${e.date} ${e.time}`;
}

export function initShowtimeManager(root) {
    if (!root || root.dataset.showtimeBound === "true") return null;
    root.dataset.showtimeBound = "true";

    const filterForm = root.querySelector("[data-st-filter]");
    const filterMovie = root.querySelector("[data-st-filter-movie]");
    const filterRoom = root.querySelector("[data-st-filter-room]");
    const filterDate = root.querySelector("[data-st-filter-date]");
    const filterStatus = root.querySelector("[data-st-filter-status]");
    const tableBody = root.querySelector("[data-st-rows]");
    const emptyEl = root.querySelector("[data-st-empty]");

    const form = root.querySelector("[data-st-form]");
    const formTitle = root.querySelector("[data-st-form-title]");
    const cancelEditBtn = root.querySelector("[data-st-cancel-edit]");
    const movieSelect = form.elements.movieId;
    const roomSelect = form.elements.roomId;

    const state = {
        movies: [],
        rooms: [],
        movieById: new Map(),
        roomById: new Map(),
        editingId: null,
        loadSeq: 0,
        initialized: false
    };

    function populateReferenceSelects() {
        const prevFilterMovie = filterMovie.value;
        const prevFilterRoom = filterRoom.value;
        const prevFormMovie = movieSelect.value;
        const prevFormRoom = roomSelect.value;

        filterMovie.replaceChildren(new Option("Tất cả phim", ""));
        movieSelect.replaceChildren(new Option("-- Chọn phim --", ""));
        for (const m of state.movies) {
            filterMovie.append(new Option(m.title, String(m.movieId)));
            if (m.status === "ACTIVE" || String(m.movieId) === prevFormMovie) {
                const suffix = m.status === "ACTIVE" ? ` (${m.durationMinutes} phút)` : " [INACTIVE]";
                movieSelect.append(new Option(`${m.title}${suffix}`, String(m.movieId)));
            }
        }
        filterMovie.value = prevFilterMovie;
        movieSelect.value = prevFormMovie;

        filterRoom.replaceChildren(new Option("Tất cả phòng", ""));
        roomSelect.replaceChildren(new Option("-- Chọn phòng --", ""));
        for (const r of state.rooms) {
            filterRoom.append(new Option(r.roomCode, String(r.roomId)));
            if (r.status === "ACTIVE" || String(r.roomId) === prevFormRoom) {
                roomSelect.append(new Option(`${r.roomCode} (${r.seatCount} ghế)`, String(r.roomId)));
            }
        }
        filterRoom.value = prevFilterRoom;
        roomSelect.value = prevFormRoom;
    }

    function resetForm() {
        state.editingId = null;
        form.reset();
        formTitle.textContent = "Tạo suất chiếu mới";
        cancelEditBtn.hidden = true;
        populateReferenceSelects();
    }

    function startEdit(st) {
        state.editingId = st.showtimeId;
        formTitle.textContent = `Cập nhật suất chiếu #${st.showtimeId}`;
        movieSelect.value = String(st.movieId);
        if (movieSelect.value !== String(st.movieId)) {
            const m = state.movieById.get(st.movieId);
            movieSelect.append(new Option(m ? `${m.title} [INACTIVE]` : `Phim #${st.movieId}`, String(st.movieId)));
            movieSelect.value = String(st.movieId);
        }
        roomSelect.value = String(st.roomId);
        const startParts = splitOffsetIso(st.startTime);
        form.elements.startDate.value = startParts.date;
        form.elements.startClock.value = startParts.time;
        form.elements.standardPrice.value = String(st.standardPrice);
        form.elements.vipPrice.value = String(st.vipPrice);
        cancelEditBtn.hidden = false;
        form.scrollIntoView({behavior: "smooth", block: "nearest"});
    }

    async function cancelShowtime(st) {
        notice("");
        try {
            await api(`/api/showtimes/${st.showtimeId}/cancel`, {method: "POST"});
            notice(`Đã hủy suất chiếu #${st.showtimeId}.`, true);
            if (state.editingId === st.showtimeId) resetForm();
            await loadShowtimes();
        } catch (error) {
            notice(mapShowtimeError(error));
        }
    }

    function renderRows(items) {
        tableBody.replaceChildren();
        if (!items.length) {
            emptyEl.textContent = "Không có suất chiếu nào phù hợp bộ lọc.";
            emptyEl.hidden = false;
            return;
        }
        emptyEl.hidden = true;
        for (const st of items) {
            const tr = document.createElement("tr");

            const tdMovie = document.createElement("td");
            const movie = state.movieById.get(st.movieId);
            const strong = document.createElement("strong");
            strong.textContent = movie ? movie.title : `Phim #${st.movieId}`;
            const sub = document.createElement("div");
            sub.className = "form-hint";
            const room = state.roomById.get(st.roomId);
            sub.textContent = `#${st.showtimeId} · ${room ? room.roomCode : `Phòng #${st.roomId}`}`;
            tdMovie.append(strong, sub);

            const tdTime = document.createElement("td");
            tdTime.textContent = formatRange(st.startTime, st.endTime);

            const tdPrice = document.createElement("td");
            tdPrice.textContent = `STD ${formatVnd(st.standardPrice)} / VIP ${formatVnd(st.vipPrice)}`;

            const tdStatus = document.createElement("td");
            const badge = document.createElement("span");
            badge.className = `status-badge ${st.status === "SCHEDULED" ? "active" : "inactive"}`;
            badge.textContent = st.status;
            tdStatus.append(badge);

            const tdActions = document.createElement("td");
            const actions = document.createElement("div");
            actions.className = "row-actions";
            if (st.status === "SCHEDULED") {
                const editBtn = document.createElement("button");
                editBtn.type = "button";
                editBtn.className = "btn btn-outline-light btn-sm-cb";
                editBtn.textContent = "Sửa";
                editBtn.onclick = () => startEdit(st);

                const cancelBtn = document.createElement("button");
                cancelBtn.type = "button";
                cancelBtn.className = "btn btn-outline-light btn-sm-cb";
                cancelBtn.textContent = "Hủy suất";
                cancelBtn.onclick = () => cancelShowtime(st);

                actions.append(editBtn, cancelBtn);
            } else {
                const muted = document.createElement("span");
                muted.className = "form-hint";
                muted.textContent = "Đã hủy";
                actions.append(muted);
            }
            tdActions.append(actions);

            tr.append(tdMovie, tdTime, tdPrice, tdStatus, tdActions);
            tableBody.append(tr);
        }
    }

    async function loadShowtimes() {
        const seq = ++state.loadSeq;
        emptyEl.textContent = "Đang tải lịch chiếu...";
        emptyEl.hidden = false;
        tableBody.replaceChildren();

        const qs = new URLSearchParams();
        if (filterMovie.value) qs.set("movieId", filterMovie.value);
        if (filterRoom.value) qs.set("roomId", filterRoom.value);
        if (filterDate.value) qs.set("date", filterDate.value);
        if (filterStatus.value) qs.set("status", filterStatus.value);

        try {
            const path = qs.toString() ? `/api/showtimes?${qs.toString()}` : "/api/showtimes";
            const items = await api(path);
            if (seq !== state.loadSeq) return;
            renderRows(items);
        } catch (error) {
            if (seq !== state.loadSeq) return;
            emptyEl.textContent = "Không thể tải lịch chiếu.";
            notice(mapShowtimeError(error));
        }
    }

    async function fetchAllMovies() {
        const all = [];
        let page = 0;
        while (true) {
            const data = await api(`/api/movies?page=${page}&size=100`);
            const items = data.items || [];
            all.push(...items);
            if (++page >= data.totalPages || !items.length) break;
        }
        return all;
    }

    async function refreshAll() {
        try {
            const [movies, rooms] = await Promise.all([
                fetchAllMovies(),
                api("/api/rooms")
            ]);
            state.movies = movies;
            state.rooms = rooms || [];
            state.movieById = new Map(state.movies.map(m => [m.movieId, m]));
            state.roomById = new Map(state.rooms.map(r => [r.roomId, r]));
            populateReferenceSelects();
            state.initialized = true;
            await loadShowtimes();
        } catch (error) {
            emptyEl.textContent = "Không thể tải dữ liệu phim/phòng chiếu.";
            notice(mapShowtimeError(error));
        }
    }

    filterForm?.addEventListener("submit", event => {
        event.preventDefault();
        loadShowtimes();
    });

    cancelEditBtn?.addEventListener("click", resetForm);

    form?.addEventListener("submit", async event => {
        event.preventDefault();
        const submit = form.querySelector("[type=submit]");
        const movieId = Number(movieSelect.value);
        const roomId = Number(roomSelect.value);
        const startDate = form.elements.startDate.value;
        const startClock = form.elements.startClock.value;
        const standardPrice = Number(form.elements.standardPrice.value);
        const vipPrice = Number(form.elements.vipPrice.value);

        if (!Number.isInteger(movieId) || movieId <= 0) return notice("Vui lòng chọn phim.");
        if (!Number.isInteger(roomId) || roomId <= 0) return notice("Vui lòng chọn phòng chiếu.");
        if (!startDate || !startClock) return notice("Vui lòng chọn ngày và giờ bắt đầu.");
        if (!Number.isInteger(standardPrice) || standardPrice <= 0 || !Number.isInteger(vipPrice) || vipPrice <= 0) {
            return notice("Giá vé STANDARD và VIP phải là số nguyên dương (VND).");
        }

        const startTime = `${startDate}T${startClock}:00+07:00`;
        const body = {movieId, roomId, startTime, standardPrice, vipPrice};

        submit.disabled = true;
        notice("");
        try {
            if (state.editingId === null) {
                const created = await api("/api/showtimes", {method: "POST", body});
                notice(`Đã tạo suất chiếu #${created.showtimeId}.`, true);
            } else {
                const updated = await api(`/api/showtimes/${state.editingId}`, {method: "PUT", body});
                notice(`Đã cập nhật suất chiếu #${updated.showtimeId}.`, true);
            }
            resetForm();
            await loadShowtimes();
        } catch (error) {
            notice(mapShowtimeError(error));
        } finally {
            submit.disabled = false;
        }
    });

    return {refreshAll, loadShowtimes, isInitialized: () => state.initialized};
}

/* Auto-mount standalone staff workspace if present */
const staffWorkspace = document.querySelector("#staff-showtimes-workspace");
if (staffWorkspace) {
    const mgr = initShowtimeManager(staffWorkspace);
    mgr?.refreshAll();
}
