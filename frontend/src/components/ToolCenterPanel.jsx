export default function ToolCenterPanel({
  mode = 'testing',
  catalog,
  project,
  loading,
  depAnalysis,
  dbReport,
  onRunSecurityScan,
  onAnalyzeDeps,
  onAnalyzeDatabase,
  onRunTests,
}) {
  return (
    <div className="stack">
      {mode === 'testing' && (
        <div className="card">
          <div className="actions" style={{ justifyContent: 'space-between' }}>
            <div>
              <h2 className="section-title">Project Verification</h2>
              <span className="muted-note">
                {project
                  ? `Active project: ${project.name} · Tests: ${project.testsPassed ? 'Passed' : 'Not Passed'} · Security: ${project.securityScanPassed ? 'Clean' : 'Pending'}`
                  : 'Select a project in Projects or Workspace to run verification.'}
              </span>
            </div>
            {project && (
              <div className="actions">
                <button type="button" onClick={onRunTests} disabled={!!loading || !project.files?.length}>
                  Run Sandbox Tests
                </button>
                <button type="button" onClick={onRunSecurityScan} disabled={!!loading || !project.files?.length}>
                  Security Scan
                </button>
                <button type="button" className="secondary" onClick={onAnalyzeDeps} disabled={!!loading}>
                  Analyze Dependencies
                </button>
                <button type="button" className="secondary" onClick={onAnalyzeDatabase} disabled={!!loading}>
                  Analyze Database
                </button>
              </div>
            )}
          </div>

          {depAnalysis && (
            <div className="info-pill" style={{ marginTop: 12 }}>
              <strong>Dependencies ({depAnalysis.projectId}):</strong>{' '}
              {(depAnalysis.dependencies || []).join(', ') || 'No external Maven dependencies found'}{' '}
              | {(depAnalysis.retrievalNotes || []).join(' ')}
            </div>
          )}

          {dbReport && (
            <div className="card" style={{ marginTop: 12, padding: 12 }}>
              <div className="actions" style={{ justifyContent: 'space-between' }}>
                <strong>Database Inspection</strong>
                <span className={`badge ${dbReport.liveConnectionActive ? 'ok' : ''}`}>
                  {dbReport.connectionStatus || (dbReport.liveConnectionActive ? 'CONNECTED' : 'NOT_CONFIGURED')}
                </span>
              </div>
              <div className="muted-note" style={{ marginTop: 6 }}>{dbReport.connectionNote}</div>
              <div style={{ marginTop: 6, fontSize: '0.84rem' }}>
                <strong>Technologies:</strong> {(dbReport.detectedTechnologies || []).join(', ') || 'None detected'} |{' '}
                <strong>ORM/Migrations:</strong> {(dbReport.ormAndMigrationTools || []).join(', ') || 'None'} |{' '}
                <strong>Entities/Collections:</strong> {(dbReport.detectedEntitiesOrCollections || []).join(', ') || 'None'}
              </div>
              {(dbReport.liveSchemas || []).length > 0 && (
                <div style={{ marginTop: 8, fontSize: '0.82rem' }}>
                  {dbReport.liveSchemas.map((s, idx) => (
                    <div key={idx}>
                      <strong>{s.targetType} ({s.schemaOrDatabase}):</strong> {s.statusMessage} —{' '}
                      {(s.tablesOrCollections || []).map((t) => t.name).join(', ') || '0 tables/collections'}
                    </div>
                  ))}
                </div>
              )}
              {(dbReport.recommendations || []).length > 0 && (
                <ul className="clean-list" style={{ marginTop: 6 }}>
                  {dbReport.recommendations.map((r, i) => <li key={i}>{r}</li>)}
                </ul>
              )}
            </div>
          )}
        </div>
      )}

      {mode === 'integrations' && (
        <div className="tool-grid">
          {(catalog || []).map((cat) => (
            <div key={cat.id} className="card stack">
              <h3 className="section-title">{cat.name}</h3>
              {(cat.tools || []).map((t) => (
                <div key={t.id} className="tool-row">
                  <div>
                    <strong>{t.name}</strong>
                    <div className="muted-note">{t.description}</div>
                  </div>
                  <span className={`badge ${t.status === 'AVAILABLE' ? 'ok' : ''}`}>
                    {t.status}
                  </span>
                </div>
              ))}
            </div>
          ))}
        </div>
      )}
    </div>
  );
}
