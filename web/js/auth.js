import {api, clearCsrf, csrfToken} from "./api.js";

let currentUser = null;
export const sessionUser = () => currentUser;
window.addEventListener("cinebook:unauthenticated", () => { currentUser = null; });

export async function loadSession() {
    try {
        currentUser = await api("/api/auth/me");
    } catch (error) {
        if (error.status !== 401) throw error;
        currentUser = null;
    }
    return currentUser;
}

export async function login(username, password) {
    currentUser = await api("/api/auth/login", {method: "POST", body: {username, password}});
    clearCsrf();
    await csrfToken();
    return currentUser;
}

export async function logout() {
    await api("/api/auth/logout", {method: "POST"});
    currentUser = null;
    clearCsrf();
}
