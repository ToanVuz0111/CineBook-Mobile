import {api} from "./api.js";

const form = document.querySelector("#revenue-filter");
const {from, to} = form.elements;
const status = document.querySelector("#revenue-status");
const results = document.querySelector("#revenue-results");
const money = new Intl.NumberFormat("vi-VN", {style: "currency", currency: "VND"});
const today = new Intl.DateTimeFormat("sv-SE", {
    timeZone: "Asia/Ho_Chi_Minh", year: "numeric", month: "2-digit", day: "2-digit"
}).format(new Date());
from.value = today.slice(0, 8) + "01";
to.value = today;
let requestId = 0;

function renderRows(selector, rows) {
    const body = document.querySelector(selector);
    body.replaceChildren();
    for (const values of rows) {
        const row = body.insertRow();
        for (const value of values) row.insertCell().textContent = value;
        row.lastElementChild.className = "text-end text-nowrap";
    }
}

async function loadReport() {
    const id = ++requestId;
    results.hidden = true;
    if (!form.checkValidity() || from.value > to.value) {
        status.textContent = "Vui lòng chọn hai ngày hợp lệ, ngày bắt đầu không sau ngày kết thúc.";
        return;
    }
    status.textContent = "Đang tải báo cáo…";
    const query = new URLSearchParams({from: from.value, to: to.value});
    try {
        const [daily, movies] = await Promise.all(["daily", "movies"].map(kind =>
            api(`/api/reports/revenue/${kind}?${query}`)));
        if (id !== requestId) return;
        document.querySelector("#revenue-gross").textContent = money.format(daily.grossRevenue);
        document.querySelector("#revenue-refund").textContent = money.format(daily.refundAmount);
        document.querySelector("#revenue-net").textContent = money.format(daily.netRevenue);
        renderRows("#revenue-days", daily.items.map(day =>
            [day.date.split("-").reverse().join("/"), money.format(day.netRevenue)]));
        renderRows("#revenue-movies", movies.items.map(movie =>
            [movie.rank, movie.title, money.format(movie.netRevenue)]));
        status.textContent = daily.items.length ? "" : "Không có giao dịch trong khoảng ngày đã chọn.";
        results.hidden = false;
    } catch (error) {
        if (id === requestId) status.textContent = error.message;
    }
}

form.addEventListener("input", () => {
    ++requestId;
    results.hidden = true;
    status.textContent = "";
});
form.addEventListener("submit", event => {
    event.preventDefault();
    loadReport();
});
loadReport();
