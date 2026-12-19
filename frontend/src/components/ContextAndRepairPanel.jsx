export default function ContextAndRepairPanel({ executionContext, modelConfig }) {
  if (!executionContext && !modelConfig) {
    return (
      <div className="card">
        <p style={{ color: 'var(--muted)', margin: 0 }}>
          No execution context recorded yet. Submit a requirement to inspect retrieved context,
          model decisions, and automated repair attempts.
        </p>
      </div>
    );
  }

  const retrieved = executionContext?.retrievedFiles || [];
  const deps = executionContext?.dependencies || [];
  const notes = executionContext?.retrievalNotes || [];
  const tasks = executionContext?.tasks || [];
  const models = executionContext?.modelDecisions || [];
  const repairs = executionContext?.repairHistory || [];

  return (
    <div className="stack">
      {modelConfig && (
        <div className="card">
          <h3 style={{ marginTop: 0 }}>Configured Model Runtime</h3>
          <div className="metric-grid">
            <div className="metric-box">
              <span className="metric-label">Active Provider</span>
              <strong>{modelConfig.provider}</strong>
            </div>
            <div className="metric-box">
              <span className="metric-label">Active Model</span>
              <strong>{modelConfig.activeModel}</strong>
            </div>
            <div className="metric-box">
              <span className="metric-label">Mode</span>
              <strong>{modelConfig.demoMode ? 'DEMO_MODE' : 'LIVE API'}</strong>
            </div>
            <div className="metric-box">
              <span className="metric-label">Max Repair Retries</span>
              <strong>{modelConfig.maxDebugRetries}</strong>
            </div>
          </div>
        </div>
      )}

      {executionContext && (
        <>
          <div className="card">
            <h3 style={{ marginTop: 0 }}>
              Project Context Discovery (v{executionContext.version || 1})
            </h3>
            {notes.map((n, idx) => (
              <div key={idx} className="info-pill">
                {n}
              </div>
            ))}
            {deps.length > 0 && (
              <p style={{ fontSize: '0.88rem' }}>
                <strong>Detected Dependencies:</strong>{' '}
                {deps.map((d) => (
                  <code key={d} style={{ marginRight: 8 }}>
                    {d}
                  </code>
                ))}
              </p>
            )}
            {retrieved.length > 0 ? (
              <table className="data-table">
                <thead>
                  <tr>
                    <th>Inspected File</th>
                    <th>Retrieval Reason</th>
                    <th>Bytes</th>
                  </tr>
                </thead>
                <tbody>
                  {retrieved.map((f) => (
                    <tr key={f.path}>
                      <td><code>{f.path}</code></td>
                      <td>{f.reason}</td>
                      <td>{f.sizeBytes}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            ) : (
              <p style={{ color: 'var(--muted)', fontSize: '0.88rem' }}>
                No pre-existing repository files were retrieved.
              </p>
            )}
          </div>

          {tasks.length > 0 && (
            <div className="card">
              <h3 style={{ marginTop: 0 }}>Decomposed Execution Plan ({tasks.length})</h3>
              <ul className="task-list">
                {tasks.map((t) => (
                  <li key={t.id}>
                    <code>{t.id}</code> [{t.ownerAgent}] — {t.title}
                  </li>
                ))}
              </ul>
            </div>
          )}

          <div className="card">
            <h3 style={{ marginTop: 0 }}>Model Selection &amp; Telemetry ({models.length})</h3>
            {models.length === 0 ? (
              <p style={{ color: 'var(--muted)', margin: 0 }}>No model calls recorded yet.</p>
            ) : (
              <table className="data-table">
                <thead>
                  <tr>
                    <th>Stage</th>
                    <th>Agent</th>
                    <th>Model</th>
                    <th>Tokens (In / Out)</th>
                    <th>Latency</th>
                  </tr>
                </thead>
                <tbody>
                  {models.map((m, i) => (
                    <tr key={i}>
                      <td>{m.stage}</td>
                      <td>{m.agentRole}</td>
                      <td><code>{m.provider}:{m.model}</code></td>
                      <td>{m.inputTokens} / {m.outputTokens}</td>
                      <td>{m.latencyMs} ms</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </div>

          <div className="card">
            <h3 style={{ marginTop: 0 }}>Automated Repair History ({repairs.length})</h3>
            {repairs.length === 0 ? (
              <p style={{ color: 'var(--muted)', margin: 0 }}>
                No repair iterations executed.
              </p>
            ) : (
              <table className="data-table">
                <thead>
                  <tr>
                    <th>Solution</th>
                    <th>Attempt</th>
                    <th>Agent</th>
                    <th>Original Error</th>
                    <th>Files Changed</th>
                    <th>Result</th>
                    <th>Duration</th>
                  </tr>
                </thead>
                <tbody>
                  {repairs.map((r, i) => (
                    <tr key={i}>
                      <td><code>{r.solutionId}</code></td>
                      <td>#{r.attempt}</td>
                      <td>{r.agentRole}</td>
                      <td style={{ maxWidth: 280, wordBreak: 'break-word' }}>{r.originalError}</td>
                      <td>{(r.filesChanged || []).join(', ')}</td>
                      <td>
                        <span className={r.passed ? 'badge ok' : 'badge fail'}>
                          {r.passed ? 'FIXED' : 'FAILED'}
                        </span>
                      </td>
                      <td>{r.durationMs} ms</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </div>
        </>
      )}
    </div>
  );
}
