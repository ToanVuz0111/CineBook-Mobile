let csrfRequest;

export class ApiError extends Error {
    constructor(status, code) {
        const messages = {
            INVALID_CREDENTIALS: "Tên đăng nhập hoặc mật khẩu chưa đúng.",
            USERNAME_ALREADY_EXISTS: "Tên đăng nhập đã được sử dụng.",
            VALIDATION_ERROR: "Vui lòng kiểm tra lại thông tin đã nhập."
        };
        const statuses = {
            0: "Không thể kết nối. Vui lòng kiểm tra kết nối và thử lại.",
            400: "Thông tin gửi lên chưa hợp lệ.",
            401: "Phiên đăng nhập không còn hiệu lực.",
            403: "Yêu cầu bị từ chối. Kiểm tra quyền truy cập hoặc tải lại trang.",
            503: "Dịch vụ tạm thời chưa sẵn sàng. Vui lòng thử lại sau."
        };
        super(Object.hasOwn(messages, code) ? messages[code] : statuses[status] || "Không thể hoàn tất yêu cầu.");
        this.status = status;
        this.code = code;
    }
}

export function clearCsrf() {
    csrfRequest = undefined;
}

export function csrfToken() {
    if (!csrfRequest) {
        csrfRequest = api("/api/auth/csrf").catch(error => {
            clearCsrf();
            throw error;
        });
    }
    return csrfRequest;
}

export async function api(path, {method = "GET", body} = {}) {
    const url = new URL(path, location.origin);
    if (url.origin !== location.origin || !url.pathname.startsWith("/api/")) {
        throw new TypeError("Expected a same-origin API path");
    }
    method = method.toUpperCase();
    const headers = new Headers({Accept: "application/json"});
    if (body !== undefined) headers.set("Content-Type", "application/json");
    const changesData = ["POST", "PUT", "PATCH", "DELETE"].includes(method);
    if (changesData) {
        const {headerName, token} = await csrfToken();
        headers.set(headerName, token);
    }
    let response;
    try {
        response = await fetch(url, {method, headers, credentials: "same-origin", mode: "same-origin",
            cache: "no-store", body: body === undefined ? undefined : JSON.stringify(body)});
    } catch {
        throw new ApiError(0);
    }
    if (response.status === 204) return null;
    const data = await response.json().catch(() => null);
    if (!response.ok) {
        if (response.status === 401 || response.status === 403) clearCsrf();
        // CSRF validation can reject a stale token before Spring checks the session.
        if (response.status === 403 && changesData && document.body.dataset.role) {
            await api("/api/auth/me");
        }
        if (response.status === 401 && url.pathname !== "/api/auth/login") {
            window.dispatchEvent(new Event("cinebook:unauthenticated"));
        }
        throw new ApiError(response.status, data?.code);
    }
    if (data === null) throw new ApiError(500);
    return data;
}
