import { useState } from 'react';

export default function WorkspaceChatPanel({
  project,
  loading,
  selectedProvider,
  selectedModel,
  onSendMessage,
  onRunAutonomous,
}) {
  const [message, setMessage] = useState('');
  const [attachedFiles, setAttachedFiles] = useState([]);

  async function handleFiles(e) {
    const fileList = Array.from(e.target.files || []);
    const loaded = [];
    for (const file of fileList.slice(0, 5)) {
      if (file.size <= 200_000) {
        const content = await file.text();
        loaded.push({ path: file.webkitRelativePath || file.name, content });
      }
    }
    setAttachedFiles(loaded);
  }

  async function handleSubmit(e) {
    e.preventDefault();
    if (!message.trim() || loading) return;
    const ok = await onSendMessage(message.trim(), attachedFiles, selectedProvider, selectedModel);
    if (ok) {
      setMessage('');
      setAttachedFiles([]);
    }
  }

  const conversation = project?.conversation || [];

  return (
    <div className="card stack">
      <div className="actions" style={{ justifyContent: 'space-between' }}>
        <div>
          <h2 style={{ margin: 0 }}>Unified AI Engineering Workspace</h2>
          <span style={{ fontSize: '0.84rem', color: 'var(--muted)' }}>
            Multi-turn context-aware engineering chat + file attachments + autonomous execution
          </span>
        </div>
        {project && onRunAutonomous && (
          <button type="button" onClick={onRunAutonomous} disabled={!!loading}>
            Run Autonomous Pipeline
          </button>
        )}
      </div>

      {!project ? (
        <p style={{ color: 'var(--muted)', margin: 0 }}>
          Create or select a project first (or submit a requirement on the Dashboard) to start a
          project-aware engineering conversation.
        </p>
      ) : (
        <>
          <div className="chat-thread">
            {conversation.length === 0 ? (
              <div style={{ color: 'var(--muted)', fontSize: '0.88rem' }}>
                No chat turns yet. Ask VELQON to explain architecture, inspect bugs, or propose
                implementation changes for <strong>{project.name}</strong>.
              </div>
            ) : (
              conversation.map((msg, idx) => (
                <div key={idx} className={`chat-bubble ${msg.role}`}>
                  <div className="chat-meta">
                    <strong>{msg.role === 'user' ? 'You' : 'VELQON'}</strong>
                    {msg.provider && msg.model && (
                      <span className="badge">{msg.provider}:{msg.model}</span>
                    )}
                    {msg.attachedFiles?.length > 0 && (
                      <span className="badge">Files: {msg.attachedFiles.join(', ')}</span>
                    )}
                  </div>
                  <pre className="chat-body">{msg.content}</pre>
                </div>
              ))
            )}
          </div>

          <form onSubmit={handleSubmit} className="stack">
            <textarea
              rows={3}
              value={message}
              onChange={(e) => setMessage(e.target.value)}
              placeholder="Ask a follow-up question, request a bug fix, or attach code files..."
              required
            />
            <div className="actions" style={{ justifyContent: 'space-between' }}>
              <label style={{ fontSize: '0.82rem', color: 'var(--muted)' }}>
                Attach files (≤200 KB):{' '}
                <input type="file" multiple onChange={handleFiles} style={{ width: 'auto' }} />
              </label>
              <button type="submit" disabled={!!loading || !message.trim()}>
                {loading === 'chat' ? 'Thinking...' : 'Send Instruction'}
              </button>
            </div>
          </form>
        </>
      )}
    </div>
  );
}
