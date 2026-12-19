export default function AuthLanding({
  authMode,
  setAuthMode,
  username,
  setUsername,
  email,
  setEmail,
  password,
  setPassword,
  error,
  onSubmit,
  theme,
  onToggleTheme,
}) {
  return (
    <div className="landing-shell">
      <header className="landing-nav">
        <div className="brand-lockup">
          <span className="brand-badge">V</span>
          <div>
            <div className="brand">VELQON</div>
            <div className="brand-sub">Think · Build · Deploy</div>
          </div>
        </div>
        <button type="button" className="secondary" onClick={onToggleTheme}>
          {theme === 'dark' ? 'Light Mode' : 'Dark Mode'}
        </button>
      </header>

      <div className="landing-grid">
        <section className="hero-panel">
          <span className="pill-accent">Autonomous Multi-Agent Engineering</span>
          <h1>Ship verified software from a single prompt.</h1>
          <p className="hero-copy">
            VELQON coordinates Architect, Developer, Tester, Debugger, Reviewer, and Security Scanner
            agents in an isolated sandbox—generating, testing, repairing, and packaging client-ready
            deliverables with real execution telemetry.
          </p>
          <div className="hero-pillars">
            <div className="pillar-card">
              <strong>1. Shared Context</strong>
              <span>Tracks requirements, retrieved files, dependencies, and task plans.</span>
            </div>
            <div className="pillar-card">
              <strong>2. Isolated Sandbox</strong>
              <span>Executes Maven builds offline in a non-root, read-only container.</span>
            </div>
            <div className="pillar-card">
              <strong>3. Auto-Repair Loop</strong>
              <span>Captures real test failures, repairs root causes, and re-verifies.</span>
            </div>
            <div className="pillar-card">
              <strong>4. Client Deliverable</strong>
              <span>Produces code, docs, security scan, and handoff summary.</span>
            </div>
          </div>
        </section>

        <section className="card auth-card">
          <div className="auth-tabs">
            <button
              type="button"
              className={authMode === 'login' ? '' : 'secondary'}
              onClick={() => setAuthMode('login')}
            >
              Sign In
            </button>
            <button
              type="button"
              className={authMode === 'register' ? '' : 'secondary'}
              onClick={() => setAuthMode('register')}
            >
              Create Account
            </button>
          </div>

          <form onSubmit={onSubmit} className="stack">
            <label className="field">
              <span>Username</span>
              <input
                value={username}
                onChange={(e) => setUsername(e.target.value)}
                placeholder="developer"
                required
              />
            </label>

            {authMode === 'register' && (
              <label className="field">
                <span>Email</span>
                <input
                  type="email"
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                  placeholder="dev@company.com"
                />
              </label>
            )}

            <label className="field">
              <span>Password</span>
              <input
                type="password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                placeholder="Minimum 6 characters"
                required
              />
            </label>

            {error && <div className="error-banner">{error}</div>}

            <button type="submit">
              {authMode === 'register' ? 'Create Workspace Account' : 'Sign In to Workspace'}
            </button>
          </form>
        </section>
      </div>
    </div>
  );
}
