import {api} from "./api.js";
import {detail, message, time} from "./booking.js";

function searchable(id, endpoint, label, render, reset) {
    const section = document.getElementById(id);
    const form = document.createElement("form");
    const caption = document.createElement("label");
    const input = document.createElement("input");
    input.type = "search";
    input.maxLength = 200;
    input.className = "form-control";
    caption.textContent = label;
    caption.append(input);
    function button(text, type = "button") {
        const b = document.createElement("button");
        b.type = type;
        b.className = "btn btn-outline-light m-1";
        b.textContent = text;
        return b;
    }
    form.append(caption,button("Search","submit"));
    const output = document.createElement("div");
    output.setAttribute("aria-live","polite");
    const prev = button("Previous"), next = button("Next");
    section.append(form,output,prev,next);
    let page = 0, generation = 0, query = "";
    async function load(target) {
        const version = ++generation;
        prev.disabled = next.disabled = true;
        output.textContent = "Loading…";
        reset?.();
        try {
            const data = await api(endpoint + "?" + new URLSearchParams({search:query,page:target,size:20}));
            if (version !== generation) return;
            page = data.page;
            output.textContent = data.items.length ? "" : "No matches.";
            render(output,data.items);
            prev.disabled = page === 0;
            next.disabled = page+1 >= data.totalPages;
        } catch (error) { if (version === generation) output.textContent = message(error); }
    }
    form.onsubmit = event => { event.preventDefault(); query=input.value.trim(); load(0); };
    prev.onclick = () => load(page-1);
    next.onclick = () => load(page+1);
    load(0);
    return () => load(0);
}

const buyer = document.getElementById("buyer");
if (buyer) searchable("customer-search","/api/staff/customers","Customer name or username",(_, rows) => {
    for (const c of rows) buyer.add(new Option(c.fullName + " · " + c.username,c.customerId));
}, () => {
    buyer.replaceChildren(new Option("Choose a customer",""));
    buyer.dispatchEvent(new Event("change"));
});
const refresh = searchable("booking-list","/api/admin/bookings","Booking ID, customer or movie",(panel,rows) => {
    for (const {booking:b,customer,staffId} of rows) {
        const button = document.createElement("button");
        button.className = "btn btn-outline-light d-block my-2 text-start";
        button.textContent = "#" + b.bookingId + " · " + customer.fullName + " (" + customer.username + ") · "
            + b.movieTitle + " · Showtime #" + b.showtimeId + " " + time(b.startTime)
            + " · Purchased " + time(b.bookedUtc) + " · " + b.status + " · " + b.totalAmount.toLocaleString() + " VND · "
            + (staffId == null ? "Online" : "Counter, staff #" + staffId);
        button.onclick = () => detail(b.bookingId);
        panel.append(button);
    }
});
document.addEventListener("booking-created",refresh);
