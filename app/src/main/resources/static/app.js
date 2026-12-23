// 01 · 02 홈 — 단축 URL 생성 (POST /api/links) 과 03 생성 완료 화면
// 회원이면 Authorization 헤더가 붙어 소유자가 연결됨 (만료 없음)

const $ = (selector) => document.querySelector(selector);

const home = $('#home');
const result = $('#result');
const form = $('#shorten-form');
const input = $('#url-input');
const button = $('#shorten-button');
const error = $('#form-error');

let currentShortUrl = '';

function showError(message) {
    error.textContent = message;
    input.setAttribute('aria-invalid', message ? 'true' : 'false');
}

function daysLeft(iso) {
    return Math.max(0, Math.round((new Date(iso) - Date.now()) / 86_400_000));
}

function applyLoginState() {
    const member = Urlio.isLoggedIn();
    // 02 홈 - 로그인 후 문구 (FR-6: 회원 링크는 만료 없음)
    $('#home-hint').textContent = member
        ? '회원 링크는 만료되지 않아요 · 마이페이지에서 삭제할 수 있어요'
        : '비회원 링크는 7일 후 만료돼요';
}

function renderResult(link) {
    currentShortUrl = link.shortUrl;
    const member = Urlio.isLoggedIn();

    const shortEl = $('#short-url');
    shortEl.textContent = Urlio.stripScheme(link.shortUrl);
    shortEl.href = link.shortUrl;
    $('#original-url').textContent = link.originalUrl;

    $('#guest-warning').hidden = member;
    $('#expiry').textContent = link.expiresAt
        ? `만료일 ${Urlio.formatDate(link.expiresAt)} (${daysLeft(link.expiresAt)}일 후) · 만료된 링크는 삭제되어 더 이상 접근할 수 없어요`
        : '만료 없음 · 마이페이지에서 언제든 관리할 수 있어요';

    const manage = $('#manage-link');
    manage.textContent = member ? '마이페이지에서 관리하기' : '로그인하고 링크 관리하기';
    manage.href = member ? '/mypage' : '/login?next=/mypage';

    home.hidden = true;
    result.hidden = false;
    $('#copy-button').focus();
}

function resetHome() {
    currentShortUrl = '';
    form.reset();
    showError('');
    result.hidden = true;
    home.hidden = false;
    input.focus();
}

form.addEventListener('submit', async (event) => {
    event.preventDefault();
    const url = input.value.trim();
    if (!url) {
        showError('단축할 URL을 입력해 주세요');
        return;
    }

    showError('');
    button.disabled = true;
    button.textContent = '만드는 중...';
    try {
        renderResult(await Urlio.api('/api/links', { method: 'POST', body: { url } }));
    } catch (e) {
        showError(e.message);
    } finally {
        button.disabled = false;
        button.textContent = '단축하기';
    }
});

$('#copy-button').addEventListener('click', () => Urlio.copy(currentShortUrl));
$('#new-button').addEventListener('click', resetHome);

applyLoginState();
