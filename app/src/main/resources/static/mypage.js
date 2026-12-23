// 06 마이페이지 — 내 링크 목록(FR-4) · 링크별 클릭 통계(FR-3) · 삭제(FR-5)
// 백엔드 응답 형식
// GET /api/users/me/links             → [{ code, shortUrl, originalUrl, createdAt, expiresAt, status }]
// GET /api/users/me/links/stats?days= → { days, links: [{ code, originalUrl, totalClicks, dailyClicks: [{ date, clicks }] }] }

const $ = (selector) => document.querySelector(selector);
const DEMO = new URLSearchParams(location.search).has('demo');
const LINE_STYLES = [
    { color: '#333333', dash: '' },
    { color: '#7a7a7a', dash: '6 4' },
    { color: '#b0b0b0', dash: '2 4' },
];
const STATUS_LABEL = { ACTIVE: '활성', EXPIRED: '만료', DELETED: '삭제', DISABLED: '비활성' };

let links = [];
let latestStats = { days: 7, links: [] };

// ---------- 데이터 ----------

async function loadLinks() {
    if (DEMO) return demoLinks();
    return (await Urlio.api('/api/users/me/links')) || [];
}

async function loadStats(days) {
    if (DEMO) return demoStats(days);
    return (await Urlio.api(`/api/users/me/links/stats?days=${days}`)) || { days, links: [] };
}

async function removeLink(code) {
    if (!DEMO) await Urlio.api(`/api/links/${encodeURIComponent(code)}`, { method: 'DELETE' });
}

// ---------- 화면 ----------

function renderLinks() {
    const clicksByCode = new Map(
        latestStats.links.map((item) => [item.code, item.totalClicks])
    );

    $('#link-count').textContent = `총 ${links.length}개`;
    $('#stat-active').textContent = `${links.filter((l) => l.status === 'ACTIVE').length}개`;
    $('#empty').hidden = links.length > 0;

    $('#link-rows').innerHTML = links.map((l) => `
        <tr>
            <td><a class="code-link" href="${Urlio.escapeHtml(l.shortUrl)}" target="_blank" rel="noopener">${Urlio.escapeHtml(Urlio.stripScheme(l.shortUrl))}</a></td>
            <td class="truncate" title="${Urlio.escapeHtml(l.originalUrl)}">${Urlio.escapeHtml(l.originalUrl)}</td>
            <td>${l.createdAt ? Urlio.formatDate(l.createdAt) : '-'}</td>
            <td class="num">${Number(clicksByCode.get(l.code) || 0).toLocaleString()}</td>
            <td>${l.expiresAt ? Urlio.formatDate(l.expiresAt) : '없음'}</td>
            <td><span class="badge badge-${Urlio.escapeHtml((l.status || '').toLowerCase())}">${STATUS_LABEL[l.status] || Urlio.escapeHtml(l.status)}</span></td>
            <td class="row-actions">
                <button class="btn btn-secondary btn-small" type="button" data-copy="${Urlio.escapeHtml(l.shortUrl)}">복사</button>
                <button class="btn btn-secondary btn-small btn-danger" type="button" data-delete="${Urlio.escapeHtml(l.code)}">삭제</button>
            </td>
        </tr>`).join('');
}

function renderStats(stats, days) {
    const dates = stats.links?.[0]?.dailyClicks?.map((item) => item.date) || [];

    const shortUrlByCode = new Map(
        links.map((l) => [l.code, l.shortUrl])
    );

    const series = (stats.links || [])
        .map((l) => {
            const daily = dates.map((date) => {
                const item = (l.dailyClicks || []).find((d) => d.date === date);
                return item ? Number(item.clicks) : 0;
            });

            return {
                ...l,
                shortUrl: shortUrlByCode.get(l.code),
                daily,
                total: Number(l.totalClicks || 0),
            };
        })
        .sort((a, b) => b.total - a.total);

    const total = series.reduce((a, s) => a + s.total, 0);
    const today = series.reduce((a, s) => a + ((s.daily || []).at(-1) || 0), 0);

    $('#stat-total').textContent = total.toLocaleString();
    $('#stat-today').textContent = today.toLocaleString();
    $('#period-label').textContent = `최근 ${days}일`;

    // 차트는 클릭이 많은 링크 3개만 · 나머지는 표에서 확인
    const top = series.slice(0, LINE_STYLES.length);
    $('#chart').innerHTML = lineChart(dates, top);
    $('#legend').innerHTML = top.map((s, i) => `
        <li><svg width="20" height="4" aria-hidden="true"><line x1="0" y1="2" x2="20" y2="2"
            stroke="${LINE_STYLES[i].color}" stroke-width="3" stroke-dasharray="${LINE_STYLES[i].dash}"/></svg>
            ${Urlio.escapeHtml(Urlio.stripScheme(s.shortUrl || s.code))}</li>`).join('');
}

/** SVG 꺾은선 차트 — 가로 격자 4줄 · 링크마다 선 하나 · 마지막 점 강조 */
function lineChart(dates, series) {
    if (!dates.length || !series.length) {
        return '<p class="empty">표시할 클릭 기록이 없어요</p>';
    }

    const W = 1100, H = 170, PAD_L = 40, PAD_R = 12, PAD_T = 10, PAD_B = 28;
    const max = Math.max(1, ...series.flatMap((s) => s.daily || []));
    const niceMax = Math.ceil(max / 4) * 4;
    const x = (i) => PAD_L + (dates.length === 1 ? 0 : (i * (W - PAD_L - PAD_R)) / (dates.length - 1));
    const y = (v) => PAD_T + (1 - v / niceMax) * (H - PAD_T - PAD_B);

    const grid = [0, 1, 2, 3, 4].map((k) => {
        const v = (niceMax * k) / 4;
        return `<line x1="${PAD_L}" x2="${W - PAD_R}" y1="${y(v)}" y2="${y(v)}" class="grid"/>
                <text x="${PAD_L - 8}" y="${y(v) + 4}" class="axis" text-anchor="end">${v.toLocaleString()}</text>`;
    }).join('');

    const step = Math.ceil(dates.length / 8);
    const labels = dates.map((d, i) => (i % step === 0 || i === dates.length - 1)
        ? `<text x="${x(i)}" y="${H - 8}" class="axis" text-anchor="middle">${d.slice(5).replace('-', '/')}</text>`
        : '').join('');

    const lines = series.map((s, i) => {
        const pts = (s.daily || []).map((v, j) => `${x(j)},${y(v)}`).join(' ');
        const last = (s.daily || []).length - 1;
        const st = LINE_STYLES[i];
        return `<polyline points="${pts}" fill="none" stroke="${st.color}" stroke-width="2"
                    stroke-dasharray="${st.dash}" stroke-linejoin="round"/>
                <circle cx="${x(last)}" cy="${y(s.daily[last] || 0)}" r="3.5" fill="${st.color}">
                    <title>${Urlio.escapeHtml(Urlio.stripScheme(s.shortUrl || s.code))} · ${dates[last]} · ${s.daily[last] || 0}회</title>
                </circle>`;
    }).join('');

    return `<svg viewBox="0 0 ${W} ${H}" preserveAspectRatio="none" width="100%" height="${H}">${grid}${labels}${lines}</svg>`;
}

function showError(e) {
    const banner = $('#page-error');
    banner.innerHTML = `${Urlio.escapeHtml(e.message)} · <a href="/mypage?demo=1">예시 데이터로 화면 보기</a>`;
    banner.hidden = false;
}

// ---------- 이벤트 ----------

$('#link-rows').addEventListener('click', async (event) => {
    const copyBtn = event.target.closest('[data-copy]');
    if (copyBtn) {
        Urlio.copy(copyBtn.dataset.copy);
        return;
    }

    const delBtn = event.target.closest('[data-delete]');
    if (!delBtn) return;
    const code = delBtn.dataset.delete;
    if (!confirm('이 링크를 삭제할까요? 삭제한 링크는 되돌릴 수 없어요.')) return;

    delBtn.disabled = true;
    try {
        await removeLink(code);
        links = links.filter((l) => l.code !== code);
        renderLinks();
        Urlio.toast('삭제했어요');
    } catch (e) {
        delBtn.disabled = false;
        Urlio.toast(e.message);
    }
});

$('#period').addEventListener('change', async (event) => {
    const days = Number(event.target.value);
    try {
        const stats = await loadStats(days);
        latestStats = stats;
        renderLinks();
        renderStats(stats, days);
    } catch (e) {
        showError(e);
    }
});

// ---------- 시작 ----------

(async function init() {
    if (!DEMO && !Urlio.isLoggedIn()) {
        location.replace('/login?next=/mypage');
        return;
    }
    try {
        const [list, stats] = await Promise.all([loadLinks(), loadStats(7)]);
        links = list;
        latestStats = stats;
        renderLinks();
        renderStats(stats, 7);
    } catch (e) {
        if (e.status === 401) {
            location.replace('/login?next=/mypage');
            return;
        }
        renderLinks();
        showError(e);
    }
})();

// ---------- 예시 데이터 (?demo=1) ----------

function demoLinks() {
    const now = Date.now();
    const day = 86_400_000;
    return [
        { code: 'aB3x9Zq', shortUrl: 'https://urlio.example.com/aB3x9Zq', originalUrl: 'https://example.com/very/long/original/url/path?utm_source=sns&utm_campaign=winter', totalClicks: 1240, createdAt: new Date(now - 20 * day).toISOString(), expiresAt: null, status: 'ACTIVE' },
        { code: 'k9Lm2Pa', shortUrl: 'https://urlio.example.com/k9Lm2Pa', originalUrl: 'https://shop.example.com/products/limited-edition?ref=insta', totalClicks: 860, createdAt: new Date(now - 12 * day).toISOString(), expiresAt: null, status: 'ACTIVE' },
        { code: 'news9Xy', shortUrl: 'https://urlio.example.com/news9Xy', originalUrl: 'https://news.example.com/2026/11/article-12345', totalClicks: 410, createdAt: new Date(now - 30 * day).toISOString(), expiresAt: new Date(now - 2 * day).toISOString(), status: 'EXPIRED' },
        { code: 'Qw7Rt2u', shortUrl: 'https://urlio.example.com/Qw7Rt2u', originalUrl: 'https://docs.example.com/guide/getting-started', totalClicks: 20, createdAt: new Date(now - 3 * day).toISOString(), expiresAt: null, status: 'ACTIVE' },
    ];
}

function demoStats(days) {
    const dates = Array.from({ length: days }, (_, i) => {
        const d = new Date(Date.now() - (days - 1 - i) * 86_400_000);
        return d.toISOString().slice(0, 10);
    });
    const wave = (base, amp, phase) =>
        dates.map((_, i) => Math.max(0, Math.round(base + amp * Math.sin(i / 1.3 + phase))));

    const demoLinks = [
        { code: 'aB3x9Zq', values: wave(140, 60, 0) },
        { code: 'k9Lm2Pa', values: wave(90, 35, 1.5) },
        { code: 'news9Xy', values: wave(30, 15, 3) },
        { code: 'Qw7Rt2u', values: wave(4, 3, 0.5) },
    ];

    return {
        days,
        links: demoLinks.map(({ code, values }) => ({
            code,
            totalClicks: values.reduce((total, clicks) => total + clicks, 0),
            dailyClicks: dates.map((date, i) => ({
                date,
                clicks: values[i],
            })),
        })),
    };
}
