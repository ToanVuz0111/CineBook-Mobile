import {loadSession, logout} from "./auth.js";

const areas = [
    ["ADMIN", "/admin/index.html", "Quản trị rạp"],
    ["STAFF", "/staff/index.html", "Quầy vé"],
    ["CUSTOMER", "/customer/index.html", "Khu vực khách hàng"]
];
export function defaultArea(user) {
    return areas.find(([role]) => user.roles.includes(role))?.[1] || "/";
}

export function notice(message, success = false) {
    const box = document.querySelector("#notice");
    box.textContent = message;
    box.classList.toggle("success", success);
    box.hidden = !message;
}

function link(path, label, style = "") {
    const a = document.createElement("a");
    a.href = path;
    a.textContent = label;
    a.className = style;
    if (location.pathname === path) a.setAttribute("aria-current", "page");
    return a;
}

function showNavigation(user) {
    const nav = document.querySelector("#account-nav");
    nav.replaceChildren();
    const actions = document.querySelector("#home-actions");
    const intro = document.querySelector("#home-intro");
    if (intro) intro.textContent = user ? "Chọn khu vực của bạn để tiếp tục." :
        "Đăng nhập để vào khu vực của bạn hoặc tạo tài khoản khách hàng mới.";
    if (!user) {
        nav.append(link("/login.html", "Đăng nhập"), link("/register.html", "Đăng ký", "btn btn-outline-light"));
        actions?.replaceChildren(link("/login.html", "Đăng nhập", "btn btn-primary"),
            link("/register.html", "Tạo tài khoản", "btn btn-outline-light"));
        return;
    }
    const name = document.createElement("span");
    name.textContent = user.username;
    const button = document.createElement("button");
    button.className = "btn btn-outline-light";
    button.textContent = "Đăng xuất";
    button.onclick = async () => {
        button.disabled = true;
        try {
            await logout();
            location.replace("/");
        } catch (error) {
            notice(error.message);
            button.disabled = false;
        }
    };
    const permitted = areas.filter(([role]) => user.roles.includes(role));
    nav.append(...permitted.map(([,path,label]) => link(path,label)), name, button);
    actions?.replaceChildren(...permitted.map(([,path,label]) => link(path,label,"btn btn-primary")));
}

export async function initNavigation() {
    window.addEventListener("cinebook:unauthenticated", () => {
        showNavigation(null);
        if (document.body.dataset.role) location.replace("/login.html?expired");
    });
    window.addEventListener("pageshow", event => {
        if (event.persisted) location.reload();
    });
    const user = await loadSession();
    showNavigation(user);
    return user;
}
