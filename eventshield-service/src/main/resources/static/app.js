const $ = id => document.getElementById(id);
let token = '';
let profile = null;
let page = 0;
let selected = null;
let generation = 0;
let refreshing = false;

function text(tag, value, cls = '') {
    const node = document.createElement(tag);
    node.textContent = value ?? '—';
    if (cls) node.className = cls;
    return node;
}

function notice(id, message, error = false) {
    $(id).textContent = message;
    $(id).classList.toggle('error', error);
}

async function request(path, method = 'GET', body, bearer = token) {
    const headers = {};
    if (bearer) headers.Authorization = 'Bearer ' + bearer;
    if (body !== undefined) headers['Content-Type'] = 'application/json';
    const response = await fetch(path, {
        method, headers, cache: 'no-store',
        body: body === undefined ? undefined : JSON.stringify(body)
    });
    const content = await response.text();
    let data;
    try { data = content ? JSON.parse(content) : null; } catch { data = null; }
    if (!response.ok) {
        const error = new Error(data?.detail || data?.message ||
            (response.status === 401 ? 'Invalid credentials or session expired.' : 'Request failed: ' + response.status));
        error.status = response.status;
        throw error;
    }
    return data;
}

function admin(path, method = 'GET', body) {
    return request('/api/v1/admin' + path, method, body);
}

function showAuth(register = false) {
    $('loginForm').hidden = register;
    $('registerForm').hidden = !register;
    $('loginTab').classList.toggle('active', !register);
    $('registerTab').classList.toggle('active', register);
    notice('authNotice', '');
}

function showKey(key) {
    $('newKey').textContent = key;
    $('keyBox').hidden = false;
    $('key').value = key;
}

function enter(grant) {
    generation++;
    token = grant.token;
    profile = grant.profile;
    selected = null;
    page = 0;
    $('authView').hidden = true;
    $('appView').hidden = false;
    $('accountBar').hidden = false;
    $('accountName').textContent = profile.username;
    $('workspaceName').textContent = profile.workspaceName;
    $('workspaceInfo').textContent = profile.username + ' · ' + profile.role + ' · ' +
        (profile.demo ? 'Demo account' : 'Personal workspace');
    $('rotateKey').hidden = profile.demo || profile.role !== 'ADMIN';
    $('key').value = profile.demo && profile.username === 'operator' ? 'local-producer-key-a' : '';
    $('keyBox').hidden = true;
    $('newKey').textContent = '';
    if (grant.producerKey) showKey(grant.producerKey);
    $('eventId').value = 'evt_' + crypto.randomUUID();
    refresh();
    loadDestinations();
}

function clearSession(message = '') {
    generation++;
    token = '';
    profile = null;
    page = 0;
    selected = null;
    refreshing = false;
    $('appView').hidden = true;
    $('accountBar').hidden = true;
    $('authView').hidden = false;
    $('events').replaceChildren();
    $('destinations').replaceChildren();
    $('detail').replaceChildren(text('h2','Delivery details'), text('p','Select an event above.'));
    $('newKey').textContent = '';
    $('key').value = '';
    $('keyBox').hidden = true;
    $('accountName').textContent = '';
    $('workspaceName').textContent = '';
    $('workspaceInfo').textContent = '';
    document.querySelectorAll('#stats strong').forEach(el => el.textContent = '—');
    for (const id of ['notice','sendResult','keyNotice']) notice(id,'');
    showAuth();
    notice('authNotice',message);
}

$('loginTab').onclick = () => showAuth();
$('registerTab').onclick = () => showAuth(true);
$('loginForm').onsubmit = async event => {
    event.preventDefault();
    const button = event.submitter;
    button.disabled = true;
    try {
        const grant = await request('/api/v1/auth/login','POST',{
            username: $('user').value, password: $('pass').value
        }, '');
        $('pass').value = '';
        enter(grant);
    } catch (error) {
        notice('authNotice',error.message,true);
    } finally { button.disabled = false; }
};

$('registerForm').onsubmit = async event => {
    event.preventDefault();
    if ($('newPass').value !== $('confirmPass').value) {
        notice('authNotice','Passwords do not match.',true);
        return;
    }
    const button = event.submitter;
    button.disabled = true;
    try {
        const grant = await request('/api/v1/auth/register','POST',{
            username: $('newUser').value, password: $('newPass').value,
            workspaceName: $('workspace').value
        }, '');
        $('registerForm').reset();
        enter(grant);
    } catch (error) {
        notice('authNotice',error.message,true);
    } finally { button.disabled = false; }
};

$('logout').onclick = async () => {
    const oldToken = token;
    clearSession('Signed out.');
    try { await request('/api/v1/auth/logout','POST',undefined,oldToken); }
    catch { if (!token) notice('authNotice','Signed out locally. Server session may expire later.',true); }
};

async function refresh() {
    if (!token || refreshing) return;
    const current = generation;
    refreshing = true;
    try {
        const [summary, events] = await Promise.all([
            admin('/summary'),
            admin('/events?size=20&page=' + page + '&status=' + encodeURIComponent($('status').value))
        ]);
        if (current !== generation) return;
        const counts = Object.fromEntries(summary.statuses.map(x => [x.status,Number(x.count)]));
        const values = [summary.events, counts.DELIVERED || 0,
            (counts.PENDING || 0) + (counts.RETRY_WAIT || 0) + (counts.IN_FLIGHT || 0),
            counts.DEAD || 0];
        document.querySelectorAll('#stats strong').forEach((el,i) => el.textContent = values[i]);
        $('events').replaceChildren();
        for (const event of events.items) {
            const row = document.createElement('tr');
            row.dataset.id = event.id;
            row.tabIndex = 0;
            const status = text('td','');
            status.append(text('span',event.status,'badge ' + event.status));
            row.append(text('td',event.external_event_id),text('td',event.event_type),status,
                text('td',new Date(event.received_at).toLocaleString()),text('td',event.route_count));
            row.onclick = () => detail(event.id);
            row.onkeydown = e => { if (e.key === 'Enter') detail(event.id); };
            $('events').append(row);
        }
        if (!events.items.length) {
            const row = document.createElement('tr');
            const cell = text('td','No matching events. Send a test event to begin.');
            cell.colSpan = 5;
            row.append(cell);
            $('events').append(row);
        }
        $('prev').disabled = page === 0;
        $('next').disabled = events.items.length < 20;
        $('page').textContent = 'Page ' + (page + 1);
        notice('notice','● Connected · updated ' + new Date().toLocaleTimeString());
        if (selected) await detail(selected);
    } catch (error) {
        if (current !== generation) return;
        if (error.status === 401) clearSession('Your session expired. Please sign in again.');
        else notice('notice',error.message,true);
    } finally {
        if (current === generation) refreshing = false;
    }
}

async function detail(id) {
    const current = generation;
    selected = id;
    try {
        const data = await admin('/events/' + id);
        if (current !== generation || selected !== id) return;
        const container = $('detail');
        container.replaceChildren(text('h2','Event ' + data.event.external_event_id),
            text('p',data.event.event_type),text('pre',data.event.payload));
        if (!data.deliveries.length) container.append(text('p','NO_ROUTE · No matching destination.'));
        for (const delivery of data.deliveries) {
            const attempts = await admin('/deliveries/' + delivery.id + '/attempts');
            if (current !== generation || selected !== id) return;
            const section = document.createElement('div');
            section.className = 'delivery';
            section.append(text('h3',delivery.status,delivery.status),text('p',delivery.id),
                text('p','Attempts: ' + delivery.attempts_total + ' · ' + (delivery.last_error || 'No error')));
            if (delivery.status === 'DEAD' && profile.role === 'ADMIN') {
                const button = text('button','Replay delivery','secondary small');
                button.onclick = async () => {
                    const reason = prompt('Why replay this delivery?');
                    if (!reason || current !== generation) return;
                    try {
                        await admin('/deliveries/' + delivery.id + '/replay','POST',{reason});
                        await refresh();
                    } catch (error) { if (current === generation) notice('notice',error.message,true); }
                };
                section.append(button);
            }
            const list = document.createElement('ul');
            for (const attempt of attempts) list.append(text('li','#' + attempt.attempt_no + ' · ' +
                attempt.outcome + ' · HTTP ' + (attempt.http_status ?? '—') + ' · ' +
                (attempt.latency_ms ?? '—') + ' ms · ' + (attempt.error_code ?? ''),attempt.outcome));
            section.append(list);
            container.append(section);
        }
    } catch (error) {
        if (current === generation && selected === id) $('detail').replaceChildren(text('p',error.message,'error'));
    }
}

async function loadDestinations() {
    const current = generation;
    try {
        const routes = await admin('/destinations');
        if (current !== generation) return;
        $('destinations').replaceChildren();
        if (!routes.length) $('destinations').append(text('p','No destinations configured.'));
        for (const route of routes) {
            const box = text('div','','route');
            box.append(text('strong',route.name),text('p',route.url),
                text('p','Events: ' + route.event_type_filter + ' · ' + (route.enabled ? 'Enabled' : 'Disabled')));
            if (profile.role === 'ADMIN') {
                const button = text('button',route.enabled ? 'Disable' : 'Enable','secondary small');
                button.onclick = async () => {
                    try {
                        await admin('/destinations/' + route.id,'PATCH',{enabled:!route.enabled});
                        if (current === generation) loadDestinations();
                    } catch (error) { if (current === generation) notice('keyNotice',error.message,true); }
                };
                box.append(button);
            }
            $('destinations').append(box);
        }
    } catch (error) {
        if (current === generation) notice('keyNotice',error.message,true);
    }
}

$('rotateKey').onclick = async () => {
    if (!confirm('Rotate your API key? The previous key will stop working immediately.')) return;
    const current = generation;
    try {
        const data = await request('/api/v1/auth/producer-key','POST');
        if (current !== generation) return;
        showKey(data.producerKey);
        notice('keyNotice','New API key generated. Save it before leaving this page.');
    } catch (error) {
        if (current === generation) notice('keyNotice',error.message,true);
    }
};

$('copyKey').onclick = async () => {
    try {
        await navigator.clipboard.writeText($('newKey').textContent);
        notice('keyNotice','API key copied.');
    } catch { notice('keyNotice','Select and copy the displayed key manually.',true); }
};
$('refresh').onclick = () => { refresh(); loadDestinations(); };
$('status').onchange = () => { page = 0; refresh(); };
$('prev').onclick = () => { page = Math.max(0,page-1); refresh(); };
$('next').onclick = () => { page++; refresh(); };

$('send').onsubmit = async event => {
    event.preventDefault();
    const current = generation;
    event.submitter.disabled = true;
    try {
        const result = await request('/api/v1/events','POST',{
            eventId: $('eventId').value,
            type: 'payment.succeeded',
            occurredAt: new Date().toISOString(),
            data: { orderId: 'ord_demo', amountMinor: 49900, currency: 'INR' }
        }, $('key').value);
        if (current !== generation) return;
        notice('sendResult',result.duplicate ? 'Duplicate recognized; original event retained.' :
            'Event accepted. Routes: ' + result.routeCount + '.');
        $('eventId').value = 'evt_' + crypto.randomUUID();
        refresh();
    } catch (error) {
        if (current === generation) notice('sendResult',error.message,true);
    } finally { event.submitter.disabled = false; }
};

setInterval(() => { if (token && !document.hidden) refresh(); }, 5000);
