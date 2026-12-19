import { useEffect, useState } from 'react';

export default function ConversationsPanel({
  apiBase,
  token,
  project,
  newChatSignal = 0,
  selectedConversationId = null,
  onConversationSaved,
  onQuotaExceeded,
}) {
  const [items, setItems] = useState([]);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(0);
  const [archived, setArchived] = useState(false);
  const [query, setQuery] = useState('');
  const [activeConv, setActiveConv] = useState(null);
  const [message, setMessage] = useState('');
  const [attachPath, setAttachPath] = useState('');
  const [attachContent, setAttachContent] = useState('');
  const [showAttach, setShowAttach] = useState(false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');

  async function loadList(targetPage = page, targetArchived = archived, targetQuery = query) {
    if (!token) return;
    setError('');
    try {
      const params = new URLSearchParams({
        archived: String(targetArchived),
        page: String(targetPage),
        size: '10',
      });
      if (targetQuery.trim()) params.set('q', targetQuery.trim());
      const res = await fetch(`${apiBase}/api/conversations?${params.toString()}`, {
        headers: { Authorization: `Bearer ${token}` },
      });
      if (!res.ok) throw new Error(`Failed to load conversations (${res.status})`);
      const data = await res.json();
      setItems(data.items || []);
      setTotal(data.total || 0);
    } catch (err) {
      setError(err.message);
    }
  }

  useEffect(() => {
    loadList(page, archived, query);
  }, [token, page, archived]);

  useEffect(() => {
    if (newChatSignal > 0 && !selectedConversationId) {
      setActiveConv(null);
      setMessage('');
    }
  }, [newChatSignal, selectedConversationId]);

  useEffect(() => {
    if (selectedConversationId && token) {
      openConversation(selectedConversationId);
    }
  }, [selectedConversationId, token]);

  async function openConversation(id) {
    setError('');
    try {
      const res = await fetch(`${apiBase}/api/conversations/${id}`, {
        headers: { Authorization: `Bearer ${token}` },
      });
      if (!res.ok) throw new Error(`Failed to open conversation (${res.status})`);
      setActiveConv(await res.json());
    } catch (err) {
      setError(err.message);
    }
  }

  async function handleSend(e) {
    e.preventDefault();
    if (!message.trim()) return;
    setLoading(true);
    setError('');
    try {
      const attachedFiles = attachPath.trim() && attachContent.trim()
        ? [{ path: attachPath.trim(), content: attachContent }]
        : [];
      const res = await fetch(`${apiBase}/api/conversations`, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bearer ${token}`,
        },
        body: JSON.stringify({
          conversationId: activeConv?.id || null,
          projectId: activeConv?.projectId || project?.id || null,
          message: message.trim(),
          attachedFiles,
        }),
      });
      const text = await res.text();
      const data = text ? JSON.parse(text) : {};
      if (res.status === 402 || data.code === 'DAILY_QUOTA_EXCEEDED') {
        onQuotaExceeded?.();
        throw new Error(data.error || 'Daily free usage limit reached.');
      }
      if (!res.ok) throw new Error(data.error || `Request failed (${res.status})`);
      setActiveConv(data);
      setMessage('');
      setAttachPath('');
      setAttachContent('');
      setShowAttach(false);
      await loadList(0, archived, query);
      onConversationSaved?.();
    } catch (err) {
      setError(err.message);
    } finally {
      setLoading(false);
    }
  }

  async function handleArchive(conv) {
    setError('');
    try {
      const res = await fetch(
        `${apiBase}/api/conversations/${conv.id}/archive`,
        {
          method: 'PUT',
          headers: {
            'Content-Type': 'application/json',
            Authorization: `Bearer ${token}`,
          },
          body: JSON.stringify({ archived: !conv.archived }),
        }
      );
      if (!res.ok) throw new Error(`Archive failed (${res.status})`);
      if (activeConv?.id === conv.id) setActiveConv(null);
      await loadList(page, archived, query);
    } catch (err) {
      setError(err.message);
    }
  }

  async function handleDelete(conv) {
    if (!window.confirm(`Delete conversation "${conv.title}" permanently?`)) return;
    setError('');
    try {
      const res = await fetch(`${apiBase}/api/conversations/${conv.id}`, {
        method: 'DELETE',
        headers: { Authorization: `Bearer ${token}` },
      });
      if (!res.ok) throw new Error(`Delete failed (${res.status})`);
      if (activeConv?.id === conv.id) setActiveConv(null);
      await loadList(page, archived, query);
    } catch (err) {
      setError(err.message);
    }
  }

  const totalPages = Math.max(1, Math.ceil(total / 10));

  return (
    <div className="split-panel">
      <div className="card split-sidebar">
        <div className="actions" style={{ justifyContent: 'space-between', marginBottom: 10 }}>
          <h3 style={{ margin: 0 }}>Conversations ({total})</h3>
          <button
            type="button"
            className="secondary"
            onClick={() => setActiveConv(null)}
          >
            + New
          </button>
        </div>

        <form
          className="actions"
          style={{ marginBottom: 10 }}
          onSubmit={(e) => {
            e.preventDefault();
            setPage(0);
            loadList(0, archived, query);
          }}
        >
          <input
            placeholder="Search conversations..."
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            style={{ marginBottom: 0, flex: 1 }}
          />
          <button type="submit" className="secondary">Go</button>
        </form>

        <div className="actions" style={{ marginBottom: 10 }}>
          <button
            type="button"
            className={!archived ? '' : 'secondary'}
            onClick={() => { setArchived(false); setPage(0); }}
          >
            Active
          </button>
          <button
            type="button"
            className={archived ? '' : 'secondary'}
            onClick={() => { setArchived(true); setPage(0); }}
          >
            Archived
          </button>
        </div>

        {items.length === 0 ? (
          <p className="muted-note">No {archived ? 'archived ' : ''}conversations found.</p>
        ) : (
          <div className="conv-list">
            {items.map((c) => (
              <div
                key={c.id}
                className={`conv-item ${activeConv?.id === c.id ? 'active' : ''}`}
                onClick={() => openConversation(c.id)}
              >
                <div className="conv-title">{c.title}</div>
                <div className="conv-meta">
                  <span>{c.messages?.length || 0} msgs</span>
                  <div className="actions" onClick={(e) => e.stopPropagation()}>
                    <button
                      type="button"
                      className="secondary btn-xs"
                      onClick={() => handleArchive(c)}
                    >
                      {c.archived ? 'Restore' : 'Archive'}
                    </button>
                    <button
                      type="button"
                      className="secondary btn-xs"
                      onClick={() => handleDelete(c)}
                    >
                      Delete
                    </button>
                  </div>
                </div>
              </div>
            ))}
          </div>
        )}

        <div className="actions" style={{ justifyContent: 'space-between', marginTop: 12 }}>
          <button
            type="button"
            className="secondary btn-xs"
            disabled={page <= 0}
            onClick={() => setPage((p) => Math.max(0, p - 1))}
          >
            Prev
          </button>
          <span className="muted-note">Page {page + 1} / {totalPages}</span>
          <button
            type="button"
            className="secondary btn-xs"
            disabled={page + 1 >= totalPages}
            onClick={() => setPage((p) => p + 1)}
          >
            Next
          </button>
        </div>
      </div>

      <div className="card split-main">
        <div className="actions" style={{ justifyContent: 'space-between', marginBottom: 12 }}>
          <div>
            <h2 className="section-title">
              {activeConv ? activeConv.title : 'New Conversation'}
            </h2>
            <p className="muted-note" style={{ margin: '4px 0 0' }}>
              {project ? `Linked project: ${project.name}` : 'Select or start a persisted session.'}
            </p>
          </div>
          {activeConv && (
            <span className="badge">{activeConv.messages?.length || 0} messages</span>
          )}
        </div>

        {error && <div className="error">{error}</div>}

        <div className="chat-log">
          {!activeConv || (activeConv.messages || []).length === 0 ? (
            <p className="muted-note">
              Start a conversation to ask architecture questions, review code, or attach files for analysis.
            </p>
          ) : (
            activeConv.messages.map((m, idx) => (
              <div key={idx} className={`chat-bubble ${m.role === 'user' ? 'user' : 'assistant'}`}>
                <div className="chat-meta">
                  <strong>{m.role === 'user' ? 'You' : 'VELQON'}</strong>
                  {m.provider && m.model && (
                    <span> · {m.provider}/{m.model}</span>
                  )}
                  {m.latencyMs > 0 && (
                    <span> · {m.latencyMs}ms · {m.inputTokens + m.outputTokens} tokens</span>
                  )}
                </div>
                <pre className="chat-content">{m.content}</pre>
              </div>
            ))
          )}
        </div>

        <form onSubmit={handleSend} style={{ marginTop: 12 }}>
          <textarea
            rows={3}
            placeholder="Ask VELQON to explain architecture, debug an issue, or plan a feature..."
            value={message}
            onChange={(e) => setMessage(e.target.value)}
            required
          />
          {showAttach && (
            <div className="grid-2" style={{ marginBottom: 8 }}>
              <input
                placeholder="File path (e.g. src/main/java/App.java)"
                value={attachPath}
                onChange={(e) => setAttachPath(e.target.value)}
              />
              <textarea
                rows={2}
                placeholder="Paste file contents..."
                value={attachContent}
                onChange={(e) => setAttachContent(e.target.value)}
              />
            </div>
          )}
          <div className="actions">
            <button type="submit" className="primary-cta" disabled={loading}>
              {loading ? 'Thinking...' : activeConv ? 'Send Reply' : 'Start Conversation'}
            </button>
            <button
              type="button"
              className="secondary"
              onClick={() => setShowAttach((v) => !v)}
            >
              {showAttach ? 'Hide Attachment' : 'Attach File'}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
