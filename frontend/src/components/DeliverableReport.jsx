export default function DeliverableReport({ project, deliverable, onDownload }) {
  if (!project) return null;

  if (!deliverable) {
    return (
      <div className="card">
        <h3 style={{ marginTop: 0 }}>Client Deliverable</h3>
        <p style={{ color: 'var(--muted)', margin: 0 }}>
          Deliverable summary will be generated once a solution completes execution and selection.
        </p>
      </div>
    );
  }

  return (
    <div className="card stack">
      <div className="actions" style={{ justifyContent: 'space-between' }}>
        <div>
          <h2 style={{ margin: 0 }}>Client Handoff Deliverable</h2>
          <span style={{ fontSize: '0.85rem', color: 'var(--muted)' }}>
            Final Status: <strong>{deliverable.finalStatus}</strong> | Build:{' '}
            <strong>{deliverable.buildStatus}</strong>
          </span>
        </div>
        {onDownload && (
          <button type="button" onClick={onDownload}>
            Download Deliverable ZIP
          </button>
        )}
      </div>

      <div className="metric-grid">
        <div className="metric-box">
          <span className="metric-label">Models Used</span>
          <strong>{(deliverable.modelsUsed || []).join(', ') || 'None'}</strong>
        </div>
        <div className="metric-box">
          <span className="metric-label">Agents Used</span>
          <strong>{(deliverable.agentsUsed || []).join(', ') || 'None'}</strong>
        </div>
        <div className="metric-box">
          <span className="metric-label">Files Created / Modified</span>
          <strong>{(deliverable.filesCreatedOrModified || []).length}</strong>
        </div>
        <div className="metric-box">
          <span className="metric-label">Repairs Completed</span>
          <strong>{deliverable.repairsCompleted}</strong>
        </div>
      </div>

      <div>
        <h4>Requirement Summary</h4>
        <p style={{ margin: 0 }}>{deliverable.requirementSummary}</p>
      </div>

      <div>
        <h4>AI Review Summary</h4>
        <p style={{ margin: 0 }}>{deliverable.reviewSummary}</p>
      </div>

      {(deliverable.securityFindings || []).length > 0 && (
        <div>
          <h4>Security Findings</h4>
          <ul>
            {deliverable.securityFindings.map((f, i) => (
              <li key={i}>{f}</li>
            ))}
          </ul>
        </div>
      )}

      {(deliverable.limitations || []).length > 0 && (
        <div>
          <h4>Verified Limitations &amp; Notes</h4>
          <ul>
            {deliverable.limitations.map((l, i) => (
              <li key={i}>{l}</li>
            ))}
          </ul>
        </div>
      )}

      <div>
        <h4>Verification &amp; Deployment Instructions</h4>
        <p style={{ margin: 0 }}>{deliverable.deploymentInstructions}</p>
      </div>
    </div>
  );
}
