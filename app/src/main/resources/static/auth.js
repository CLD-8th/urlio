// Urlio 공통 — 로그인 상태(JWT) · API 호출 · 헤더 · 토스트
// POST /api/users/login → { accessToken, refreshToken, loginId }

const Urlio = (() => {
    const KEY = 'urlio.auth';

    function session() {
        try {
            return JSON.parse(localStorage.getItem(KEY)) || null;
        } catch {
            return null;
        }
    }

    function saveSession(data) {
        localStorage.setItem(KEY, JSON.stringify({
            accessToken: data.accessToken,
            refreshToken: data.refreshToken,
            loginId: data.loginId,
        }));
    }

    function clearSession() {
        localStorage.removeItem(KEY);
    }

    function isLoggedIn() {
        return Boolean(session()?.accessToken);
    }

    /** fetch + JSON · 로그인 상태면 Authorization 헤더 추가 · 실패하면 { status, message } 를 throw */
    async function api(path, { method = 'GET', body, auth = true } = {}) {
        const headers = {};
        if (body !== undefined) headers['Content-Type'] = 'application/json';
        const s = session();
        if (auth && s?.accessToken) headers.Authorization = `Bearer ${s.accessToken}`;

        let response;
        try {
            response = await fetch(path, {
                method,
                headers,
                body: body === undefined ? undefined : JSON.stringify(body),
            });
        } catch {
            throw { status: 0, message: '서버에 연결할 수 없어요. 잠시 후 다시 시도해 주세요' };
        }

        const text = await response.text();
        let data = null;
        try {
            data = text ? JSON.parse(text) : null;
        } catch {
            data = null;
        }

        if (!response.ok) {
            if (response.status === 401 && auth && s) clearSession();
            throw {
                status: response.status,
                message: data?.message || defaultMessage(response.status),
            };
        }
        return data;
    }

    function defaultMessage(status) {
        if (status === 400) return '잘못된 요청입니다';
        if (status === 401) return '로그인이 필요해요';
        if (status === 403) return '권한이 없어요';
        if (status === 404) return '아직 준비되지 않은 기능이에요';
        return '잠시 후 다시 시도해 주세요';
    }

    async function logout() {
        const s = session();
        try {
            await api('/api/users/logout', { method: 'POST', body: { refreshToken: s?.refreshToken } });
        } catch {
            // 서버 응답과 관계없이 브라우저의 토큰은 삭제
        }
        clearSession();
        location.href = '/';
    }

    /** 02 · 04 · 05 · 06 공통 헤더 — 비회원(로그인 · 회원가입) / 회원(계정 · 마이페이지 · 로그아웃) */
    function renderHeader() {
        const header = document.querySelector('#site-header');
        if (!header) return;

        const s = session();
        const actions = s?.accessToken
            ? `<span class="header-user">${escapeHtml(s.loginId || '회원')}</span>
               <a class="btn btn-secondary btn-small" href="/mypage">마이페이지</a>
               <button class="btn btn-primary btn-small" type="button" id="logout-button">로그아웃</button>`
            : `<a class="btn btn-secondary btn-small" href="/login">로그인</a>
               <a class="btn btn-primary btn-small" href="/signup">회원가입</a>`;

        header.innerHTML = `
            <a class="logo" href="/"><span class="logo-mark" aria-hidden="true"></span>Urlio</a>
            <nav class="header-actions" aria-label="계정">${actions}</nav>`;

        header.querySelector('#logout-button')?.addEventListener('click', logout);
    }

    function toast(message) {
        let el = document.querySelector('#toast');
        if (!el) {
            el = document.createElement('div');
            el.id = 'toast';
            el.className = 'toast';
            el.setAttribute('role', 'status');
            el.setAttribute('aria-live', 'polite');
            document.body.appendChild(el);
        }
        el.textContent = message;
        el.classList.add('show');
        clearTimeout(toast.timer);
        toast.timer = setTimeout(() => el.classList.remove('show'), 1800);
    }

    async function copy(text) {
        try {
            await navigator.clipboard.writeText(text);
        } catch {
            // clipboard API 를 쓸 수 없는 환경(http 등) 대비
            const temp = document.createElement('textarea');
            temp.value = text;
            document.body.appendChild(temp);
            temp.select();
            document.execCommand('copy');
            temp.remove();
        }
        toast('복사했어요');
    }

    function escapeHtml(value) {
        return String(value ?? '').replace(/[&<>"']/g, (c) => ({
            '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;',
        })[c]);
    }

    function formatDate(iso) {
        if (!iso) return '-';
        const d = new Date(iso);
        const pad = (n) => String(n).padStart(2, '0');
        return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
    }

    function stripScheme(url) {
        return String(url || '').replace(/^https?:\/\//, '');
    }

    /** 로그인 후 돌아갈 주소 · 다른 사이트로 보내지 않도록 / 로 시작하는 경로만 허용 */
    function nextPath(fallback = '/') {
        const next = new URLSearchParams(location.search).get('next');
        return next && next.startsWith('/') && !next.startsWith('//') ? next : fallback;
    }

    document.addEventListener('DOMContentLoaded', renderHeader);

    return {
        session, saveSession, clearSession, isLoggedIn, api, logout,
        toast, copy, escapeHtml, formatDate, stripScheme, nextPath,
    };
})();
