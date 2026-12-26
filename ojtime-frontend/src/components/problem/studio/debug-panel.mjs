const labels = {
  starting: '正在编译调试版本', running: '正在执行', pausing: '正在暂停',
  paused: '已暂停', exited: '程序已退出', stopped: '调试已停止', failed: '调试失败',
  timeout: '调试超时', trace_limit: '已达到记录上限', compile_error: '调试编译失败'
};
const controls = { next: '单步跳过', step: '单步进入', finish: '单步跳出',
  continue: '继续', pause: '暂停', stop: '停止' };

export function mountDebugger(root, { studio, readProject, onLocation = () => {}, onDiagnostics = () => {} }) {
  const dom = root.ownerDocument;
  let session;
  let source;
  let busy = false;
  let history = [];
  let index = 0;
  let follow = true;
  let unsubscribe;
  let closed = false;
  let message = '';
  const items = {};

  function element(tag, text, parent, className) {
    const node = dom.createElement(tag);
    if (text) node.textContent = text;
    if (className) node.className = className;
    parent.append(node);
    return node;
  }

  element('h2', '调试', root, 'debug-title');
  const toolbar = element('div', '', root, 'debug-actions');
  const start = element('button', '启动调试', toolbar, 'primary');
  start.type = 'button';
  for (const [action, label] of Object.entries(controls)) {
    const button = items[action] = element('button', label, toolbar);
    button.type = 'button';
    button.addEventListener('click', () => command(action));
  }
  const status = element('p', '', root, 'debug-meta');
  status.setAttribute('role', 'status');
  const replay = element('label', '停点回看', root, 'replay');
  const range = element('input', '', replay);
  range.type = 'range';
  range.min = '0';
  range.step = '1';
  const replayLabel = element('span', '', replay, 'debug-meta');
  const line = element('p', '', root, 'debug-meta');
  element('h3', '局部变量与参数', root);
  const values = element('ul', '', root);
  element('h3', '调用栈', root);
  const stack = element('ul', '', root);

  function active() {
    return ['starting', 'running', 'pausing', 'paused'].includes(session?.status);
  }

  function render() {
    if (closed) return;
    start.disabled = busy || active();
    for (const [action, button] of Object.entries(items)) {
      button.disabled = busy || (action === 'stop' ? !active() :
        session?.status !== (action === 'pause' ? 'running' : 'paused'));
    }
    status.textContent = [session ? labels[session.status] : '等待启动', message].filter(Boolean).join(' · ');
    range.max = String(Math.max(0, history.length - 1));
    range.value = String(index);
    range.disabled = history.length < 2;
    replayLabel.textContent = history.length ? (index + 1) + ' / ' + history.length : '0 / 0';

    const event = history[index];
    const snapshot = event?.snapshot;
    line.textContent = snapshot?.location?.file
      ? snapshot.location.file + ':' + snapshot.location.line + ' · GDB 停点' : '';
    values.replaceChildren();
    stack.replaceChildren();
    for (const variable of snapshot?.variables ?? []) {
      const changed = event.variableChanges.find(item => item.name === variable.name);
      const value = variable.value ?? '未知';
      element('li', variable.name + ' = ' + (changed ? changed.before + ' → ' + value : value),
        values, changed ? 'changed' : '');
    }
    for (const frame of snapshot?.stack ?? []) {
      element('li', (frame.function ?? '未知函数') + (frame.file ? ' · ' + frame.file + ':' + frame.line : ''), stack);
    }
    if (!values.childNodes.length) element('li', '暂无停点变量', values);
    if (!stack.childNodes.length) element('li', '暂无停点栈帧', stack);
    onLocation(snapshot?.location ?? null, source);
  }

  async function command(action) {
    if (busy || !session) return;
    busy = true;
    message = '';
    render();
    try {
      const updated = await studio.debug(session.id, action, session.lastSequence);
      if (!closed && updated.lastSequence >= session.lastSequence) session = updated;
    } catch (error) {
      message = error.message;
    } finally {
      busy = false;
      render();
    }
  }

  start.addEventListener('click', async () => {
    if (busy || active()) return;
    busy = true;
    history = [];
    index = 0;
    follow = true;
    message = '';
    unsubscribe?.();
    render();
    try {
      source = readProject();
      const created = await studio.createDebug(source);
      if (closed) {
        void studio.debug(created.id, 'stop', created.lastSequence).catch(() => {});
        return;
      }
      session = created;
      unsubscribe = studio.subscribe(created.id, batch => {
        if (closed || session.id !== created.id) return;
        const events = batch.events;
        history.push(...events.filter(event => event.snapshot && !event.snapshot.exited));
        if (follow) index = Math.max(0, history.length - 1);
        const last = events.at(-1);
        const relevantMessage = events.filter(event => event.message).at(-1)?.message;
        if (relevantMessage) message = relevantMessage;
        // Command controls are based on the current server cursor, not the replay cursor.
        if (batch.lastSequence >= session.lastSequence) {
          session = { ...session, status: batch.status, lastSequence: batch.lastSequence };
        }
        if (last && batch.status === 'compile_error') {
          void studio.getSession(created.id).then(item => {
            if (!closed && session.id === created.id) onDiagnostics(item.diagnostics ?? []);
          }).catch(() => {});
        }
        render();
      }, { onDisconnect: () => { message = '事件连接已断开。'; render(); } });
    } catch (error) {
      message = error.message;
    } finally {
      busy = false;
      render();
    }
  });

  range.addEventListener('input', () => {
    index = Number(range.value);
    follow = index === history.length - 1;
    render();
  });
  render();

  return () => {
    closed = true;
    unsubscribe?.();
    if (session && active()) void studio.debug(session.id, 'stop', session.lastSequence).catch(() => {});
    onLocation(null, source);
    root.replaceChildren();
  };
}
