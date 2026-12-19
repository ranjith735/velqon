export default function AnalyticsPanel({ projects = [], quotaStatus, user }) {
  const totalProjects = projects.length;
  const projectTestsOk = (p) => p.testsPassed || (p.solutions || []).some((s) => s.testsPassed);
  const projectSecOk = (p) => p.securityScanPassed || (p.solutions || []).some((s) => s.securityScanPassed);
  const projectCov = (p) => {
    if (typeof p.coveragePercent === 'number') return p.coveragePercent;
    const sel = (p.solutions || []).find((s) => s.solutionId === p.selectedSolutionId) || (p.solutions || [])[0];
    return typeof sel?.coveragePercent === 'number' ? sel.coveragePercent : null;
  };
  const testedProjects = projects.filter(projectTestsOk).length;
  const deployedProjects = projects.filter((p) => p.status === 'DEPLOYED').length;

  const allCoverages = projects
    .flatMap((p) => (p.solutions?.length ? p.solutions.map((s) => s.coveragePercent) : [p.coveragePercent]))
    .filter((c) => typeof c === 'number');
  const avgCoverage =
    allCoverages.length > 0
      ? `${(allCoverages.reduce((a, b) => a + b, 0) / allCoverages.length).toFixed(1)}%`
      : 'Unavailable';

  return (
    <div className="stack">
      <div className="insights-strip">
        <div className="insight-stat">
          <div className="insight-label">Projects</div>
          <div className="insight-value">{totalProjects}</div>
        </div>
        <div className="insight-stat">
          <div className="insight-label">Tests Passing</div>
          <div className="insight-value">{testedProjects} / {totalProjects}</div>
        </div>
        <div className="insight-stat">
          <div className="insight-label">Deployed</div>
          <div className="insight-value">{deployedProjects}</div>
        </div>
        <div className="insight-stat">
          <div className="insight-label">Avg Measured Coverage</div>
          <div className="insight-value">{avgCoverage}</div>
        </div>
        <div className="insight-stat">
          <div className="insight-label">Tokens Consumed</div>
          <div className="insight-value">
            {user ? `${user.tokensUsed} / ${user.tokenLimit}` : 'Unavailable'}
          </div>
        </div>
        <div className="insight-stat">
          <div className="insight-label">Daily Quota (IST)</div>
          <div className="insight-value">
            {quotaStatus ? `${quotaStatus.dailyUsed} / ${quotaStatus.dailyLimit}` : 'Unavailable'}
          </div>
        </div>
      </div>

      <div className="card">
        <h2 className="section-title">Measured Build &amp; Verification Telemetry</h2>
        {projects.length === 0 ? (
          <p className="muted-note">No project telemetry yet. Run a build from Home to record metrics.</p>
        ) : (
          <table className="compare">
            <thead>
              <tr>
                <th>Project</th>
                <th>Status</th>
                <th>Solutions</th>
                <th>Tests</th>
                <th>Security</th>
                <th>Coverage</th>
              </tr>
            </thead>
            <tbody>
              {projects.map((p) => {
                const cov = projectCov(p);
                return (
                <tr key={p.id}>
                  <td><strong>{p.name}</strong></td>
                  <td><span className="badge">{p.status}</span></td>
                  <td>{p.solutions?.length || 1}</td>
                  <td>{projectTestsOk(p) ? 'Passed' : 'Not Passed'}</td>
                  <td>{projectSecOk(p) ? 'Clean' : 'Pending'}</td>
                  <td>{cov !== null ? `${cov.toFixed(1)}%` : 'Unavailable'}</td>
                </tr>
                );
              })}
            </tbody>
          </table>
        )}
      </div>
    </div>
  );
}
