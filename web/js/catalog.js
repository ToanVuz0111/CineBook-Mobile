import {api} from "./api.js";
import {notice} from "./navigation.js";

const grid = document.querySelector("#catalog-grid");
const stateBox = document.querySelector("#catalog-state");
const detailBox = document.querySelector("#movie-detail");
const searchForm = document.querySelector("#catalog-search-form");
const searchInput = document.querySelector("#catalog-search-input");
const pagerInfo = document.querySelector("#catalog-page-info");
const prevBtn = document.querySelector("#catalog-prev");
const nextBtn = document.querySelector("#catalog-next");

const state = {page: 0, size: 9, search: "", totalPages: 0, detailSeq: 0, showtimeSeq: 0};

function cinemaErrorMessage(error) {
    const map = {
        MOVIE_NOT_FOUND: "Không tìm thấy phim yêu cầu.",
        VALIDATION_ERROR: "Tham số tìm kiếm không hợp lệ."
    };
    return map[error.code] || error.message || "Không thể tải danh sách phim.";
}

function formatShowtimeSlot(startIso, endIso) {
    const s = /^(\d{4}-\d{2}-\d{2})T(\d{2}:\d{2})/.exec(startIso || "");
    const e = /^(\d{4}-\d{2}-\d{2})T(\d{2}:\d{2})/.exec(endIso || "");
    if (!s) return startIso || "";
    return `${s[1]} · ${s[2]}${e ? `–${e[2]}` : ""}`;
}

function formatVnd(amount) {
    return `${Number(amount).toLocaleString("vi-VN")} ₫`;
}

async function loadMovieShowtimes(movieId, dateValue, listEl, statusEl) {
    const seq = ++state.showtimeSeq;
    statusEl.textContent = "Đang tải lịch chiếu...";
    statusEl.hidden = false;
    listEl.replaceChildren();
    const qs = new URLSearchParams({movieId: String(movieId)});
    if (dateValue) qs.set("date", dateValue);
    try {
        const items = await api(`/api/showtimes?${qs.toString()}`);
        if (seq !== state.showtimeSeq) return;
        const upcoming = items.filter(st => st.status === "SCHEDULED" && Date.parse(st.startTime) > Date.now());
        if (!upcoming.length) {
            statusEl.textContent = dateValue
                ? `Chưa có suất chiếu sắp tới vào ngày ${dateValue}.`
                : "Hiện chưa có suất chiếu sắp tới cho phim này.";
            statusEl.hidden = false;
            return;
        }
        statusEl.hidden = true;
        for (const st of upcoming) {
            const slot = document.createElement("div");
            slot.className = "showtime-pill";
            const time = document.createElement("strong");
            time.textContent = formatShowtimeSlot(st.startTime, st.endTime);
            const meta = document.createElement("span");
            meta.className = "form-hint";
            meta.textContent = `Phòng #${st.roomId} · STD ${formatVnd(st.standardPrice)} · VIP ${formatVnd(st.vipPrice)}`;
            slot.append(time, meta);
            listEl.append(slot);
        }
    } catch (error) {
        if (seq !== state.showtimeSeq) return;
        statusEl.textContent = "Không thể tải lịch chiếu.";
        notice(cinemaErrorMessage(error));
    }
}

function renderDetail(movie) {
    if (!detailBox) return;
    detailBox.replaceChildren();
    const head = document.createElement("div");
    head.className = "detail-head";

    const titleWrap = document.createElement("div");
    const h3 = document.createElement("h3");
    h3.textContent = movie.title;
    const meta = document.createElement("div");
    meta.className = "movie-meta";
    meta.textContent = `Thời lượng: ${movie.durationMinutes} phút · Khởi chiếu: ${movie.releaseDate || "Đang cập nhật"}`;
    titleWrap.append(h3, meta);

    const closeBtn = document.createElement("button");
    closeBtn.type = "button";
    closeBtn.className = "btn btn-outline-light btn-sm-cb";
    closeBtn.textContent = "Đóng";
    closeBtn.onclick = () => { detailBox.hidden = true; };

    head.append(titleWrap, closeBtn);

    const chips = document.createElement("div");
    chips.className = "chip-row";
    for (const genre of movie.genres) {
        const chip = document.createElement("span");
        chip.className = "genre-chip";
        chip.textContent = genre;
        chips.append(chip);
    }

    const schedHead = document.createElement("div");
    schedHead.className = "detail-schedule-head";
    const schedTitle = document.createElement("h4");
    schedTitle.textContent = "Lịch chiếu (giờ Việt Nam +07:00)";
    const dateForm = document.createElement("form");
    dateForm.className = "search-bar";
    const dateInput = document.createElement("input");
    dateInput.type = "date";
    dateInput.className = "form-control";
    dateInput.setAttribute("aria-label", "Lọc lịch chiếu theo ngày");
    const filterBtn = document.createElement("button");
    filterBtn.type = "submit";
    filterBtn.className = "btn btn-outline-light btn-sm-cb";
    filterBtn.textContent = "Lọc ngày";
    dateForm.append(dateInput, filterBtn);
    schedHead.append(schedTitle, dateForm);

    const stStatus = document.createElement("p");
    stStatus.className = "empty-note";
    const stList = document.createElement("div");
    stList.className = "showtime-list";

    dateForm.addEventListener("submit", event => {
        event.preventDefault();
        loadMovieShowtimes(movie.movieId, dateInput.value, stList, stStatus);
    });

    detailBox.append(head, chips, schedHead, stStatus, stList);
    detailBox.hidden = false;
    detailBox.scrollIntoView({behavior: "smooth", block: "nearest"});
    loadMovieShowtimes(movie.movieId, "", stList, stStatus);
}

async function openDetail(movieId) {
    const seq = ++state.detailSeq;
    notice("");
    try {
        const movie = await api(`/api/movies/${movieId}`);
        if (seq !== state.detailSeq) return;
        renderDetail(movie);
    } catch (error) {
        if (seq !== state.detailSeq) return;
        notice(cinemaErrorMessage(error));
    }
}

function renderMovies(pageData) {
    grid.replaceChildren();
    state.totalPages = pageData.totalPages;
    const total = pageData.totalElements;

    if (!pageData.items.length) {
        stateBox.textContent = state.search
            ? `Không tìm thấy phim phù hợp với "${state.search}".`
            : "Hiện chưa có phim đang chiếu.";
        stateBox.hidden = false;
    } else {
        stateBox.hidden = true;
        for (const movie of pageData.items) {
            const card = document.createElement("article");
            card.className = "movie-tile";

            const top = document.createElement("div");
            const h3 = document.createElement("h3");
            h3.textContent = movie.title;
            const meta = document.createElement("div");
            meta.className = "movie-meta";
            meta.textContent = `${movie.durationMinutes} phút · ${movie.releaseDate || "Chưa rõ ngày"}`;
            const chips = document.createElement("div");
            chips.className = "chip-row";
            for (const g of movie.genres) {
                const span = document.createElement("span");
                span.className = "genre-chip";
                span.textContent = g;
                chips.append(span);
            }
            top.append(h3, meta, chips);

            const btn = document.createElement("button");
            btn.type = "button";
            btn.className = "btn btn-outline-light btn-sm-cb";
            btn.textContent = "Xem chi tiết";
            btn.onclick = () => openDetail(movie.movieId);

            card.append(top, btn);
            grid.append(card);
        }
    }

    pagerInfo.textContent = total === 0
        ? "0 phim"
        : `Trang ${pageData.page + 1} / ${Math.max(1, pageData.totalPages)} (${total} phim)`;
    prevBtn.disabled = pageData.page <= 0;
    nextBtn.disabled = pageData.page + 1 >= pageData.totalPages;
}

async function loadCatalog() {
    if (!grid) return;
    stateBox.textContent = "Đang tải danh sách phim...";
    stateBox.hidden = false;
    grid.replaceChildren();
    const qs = new URLSearchParams({
        page: String(state.page),
        size: String(state.size),
        status: "ACTIVE"
    });
    if (state.search) qs.set("search", state.search);
    try {
        const data = await api(`/api/movies?${qs.toString()}`);
        renderMovies(data);
    } catch (error) {
        stateBox.textContent = "Không thể tải danh sách phim.";
        notice(cinemaErrorMessage(error));
    }
}

if (searchForm) {
    searchForm.addEventListener("submit", event => {
        event.preventDefault();
        state.search = searchInput.value.trim();
        state.page = 0;
        if (detailBox) detailBox.hidden = true;
        loadCatalog();
    });
    prevBtn?.addEventListener("click", () => {
        if (state.page > 0) {
            state.page -= 1;
            loadCatalog();
        }
    });
    nextBtn?.addEventListener("click", () => {
        if (state.page + 1 < state.totalPages) {
            state.page += 1;
            loadCatalog();
        }
    });
    loadCatalog();
}
