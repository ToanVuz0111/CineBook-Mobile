import {api} from "./api.js";
import {login} from "./auth.js";
import {defaultArea, initNavigation, notice} from "./navigation.js";

const form = document.querySelector("#auth-form");
const registration = form?.dataset.action === "register";
const params = new URLSearchParams(location.search);

if (params.has("registered")) notice("Đã tạo tài khoản. Bạn có thể đăng nhập.", true);
if (params.has("expired")) notice("Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.");

try {
    const user = await initNavigation();
    if (form && user) location.replace(defaultArea(user));
} catch (error) {
    notice(error.message);
}

if (form) {
    const fields = form.elements;
    const submit = form.querySelector("[type=submit]");
    const toggle = form.querySelector("[data-toggle-password]");
    toggle?.addEventListener("click", () => {
        const visible = fields.password.type === "password";
        fields.password.type = visible ? "text" : "password";
        toggle.textContent = visible ? "Ẩn" : "Hiện";
        toggle.setAttribute("aria-pressed", String(visible));
    });
    form.addEventListener("input", () => {
        for (const field of form.querySelectorAll("input")) field.setCustomValidity("");
    });
    form.addEventListener("submit", async event => {
        event.preventDefault();
        if (submit.disabled) return;
        const username = fields.username.value.trim();
        const password = fields.password.value;
        if (!username) fields.username.setCustomValidity("Vui lòng nhập tên đăng nhập.");
        if (!password.trim() || new TextEncoder().encode(password).length > 72)
            fields.password.setCustomValidity("Mật khẩu phải có nội dung và tối đa 72 byte UTF-8.");
        if (registration && !fields.fullName.value.trim())
            fields.fullName.setCustomValidity("Vui lòng nhập họ tên.");
        if (registration && password !== fields.confirmPassword.value)
            fields.confirmPassword.setCustomValidity("Mật khẩu xác nhận chưa khớp.");
        if (!form.reportValidity()) return;
        submit.disabled = true;
        notice("");
        try {
            if (registration) {
                await api("/api/auth/register", {method: "POST", body: {
                    username, password, fullName: fields.fullName.value.trim(), email: fields.email.value.trim() || null
                }});
                location.replace("/login.html?registered");
            } else {
                const user = await login(username, password);
                location.replace(defaultArea(user));
            }
        } catch (error) {
            notice(error.message);
            submit.disabled = false;
        }
    });
    submit.disabled = false;
}
