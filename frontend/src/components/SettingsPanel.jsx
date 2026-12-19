import { useState } from 'react';
import ModelRegistryPanel from './ModelRegistryPanel.jsx';
import SubscriptionPanel from './SubscriptionPanel.jsx';

const SETTINGS_TABS = [
  { id: 'account', label: 'Account' },
  { id: 'models', label: 'Models' },
  { id: 'usage', label: 'Usage' },
  { id: 'billing', label: 'Billing' },
  { id: 'integrations', label: 'Integrations' },
  { id: 'security', label: 'Security' },
  { id: 'appearance', label: 'Appearance' },
];

export default function SettingsPanel({
  user,
  modelConfig,
  selectedProvider,
  setSelectedProvider,
  selectedModel,
  setSelectedModel,
  quotaStatus,
  onCheckout,
  checkoutMessage,
  projects,
  toolCatalog,
  theme,
  setTheme,
  fontScale,
  setFontScale,
  density,
  setDensity,
  onOpenConversations,
  onLogout,
  initialTab = 'account',
}) {
  const [tab, setTab] = useState(initialTab);

  return (
    <div className="split-panel">
      <div className="card split-sidebar">
        <div className="settings-nav">
          {SETTINGS_TABS.map((t) => (
            <button
              key={t.id}
              type="button"
              className={`settings-tab-btn ${tab === t.id ? 'active' : ''}`}
              onClick={() => setTab(t.id)}
            >
              {t.label}
            </button>
          ))}
        </div>
      </div>

      <div className="split-main">
        {tab === 'account' && (
          <div className="card">
            <h2 className="section-title">Account</h2>
            {user ? (
              <div className="grid-2">
                <div className="info-box">
                  <div className="muted-note">Username</div>
                  <strong>{user.username}</strong>
                </div>
                <div className="info-box">
                  <div className="muted-note">Email</div>
                  <strong>{user.email || 'Not set'}</strong>
                </div>
                <div className="info-box">
                  <div className="muted-note">Plan Tier</div>
                  <strong>{quotaStatus?.planTier || 'FREE'}</strong>
                </div>
                <div className="info-box">
                  <div className="muted-note">Cumulative Tokens Used</div>
                  <strong>{user.tokensUsed} / {user.tokenLimit}</strong>
                </div>
              </div>
            ) : (
              <p className="muted-note">Loading account details...</p>
            )}
            <div className="actions" style={{ marginTop: 16 }}>
              <button
                type="button"
                className="secondary"
                onClick={() => {
                  if (window.confirm('Sign out of your VELQON session?')) onLogout();
                }}
              >
                Logout
              </button>
            </div>
          </div>
        )}

        {tab === 'models' && (
          <ModelRegistryPanel
            modelConfig={modelConfig}
            selectedProvider={selectedProvider}
            setSelectedProvider={setSelectedProvider}
            selectedModel={selectedModel}
            setSelectedModel={setSelectedModel}
          />
        )}

        {tab === 'usage' && (
          <div className="card">
            <h2 style={{ marginTop: 0 }}>Usage &amp; Daily Execution Limits</h2>
            {quotaStatus ? (
              <>
                <div className="grid-3">
                  <div className="info-box">
                    <div className="muted-note">Active Plan</div>
                    <strong>{quotaStatus.planTier}</strong>
                  </div>
                  <div className="info-box">
                    <div className="muted-note">Used Today (IST)</div>
                    <strong>{quotaStatus.dailyUsed} / {quotaStatus.dailyLimit}</strong>
                  </div>
                  <div className="info-box">
                    <div className="muted-note">Remaining Today</div>
                    <strong>{quotaStatus.remaining}</strong>
                  </div>
                </div>
                <p className="muted-note" style={{ marginTop: 12 }}>
                  {quotaStatus.resetDisplay || 'Resets daily at midnight IST.'} Quota enforcement is atomic and persisted in MongoDB.
                </p>
              </>
            ) : (
              <p className="muted-note">Usage status unavailable.</p>
            )}
          </div>
        )}

        {tab === 'billing' && (
          <SubscriptionPanel
            quotaStatus={quotaStatus}
            onCheckout={onCheckout}
            checkoutMessage={checkoutMessage}
          />
        )}

        {tab === 'integrations' && (
          <div className="card">
            <h2 className="section-title">Integrations</h2>
            <div className="grid-2" style={{ marginBottom: 12 }}>
              <div className="info-box">
                <div className="muted-note">Owned Projects</div>
                <strong>{projects.length}</strong>
              </div>
              <div className="info-box">
                <div className="muted-note">Tool Categories</div>
                <strong>{toolCatalog.length}</strong>
              </div>
            </div>
            <p className="muted-note">
              Unconfigured external integrations (CVE scanner, CI/CD push, cloud deploy) remain explicitly marked NOT_CONFIGURED until valid credentials are supplied.
            </p>
          </div>
        )}

        {tab === 'security' && (
          <div className="card">
            <h2 style={{ marginTop: 0 }}>Security &amp; Isolation Controls</h2>
            <ul className="clean-list">
              <li>JWT stored in browser <code>sessionStorage</code> (never passed in URL query strings).</li>
              <li>Strict server-side owner checks on projects, jobs, SSE streams, and conversations.</li>
              <li>Untrusted generated code executes in an isolated non-root offline sandbox via <code>sandbox-proxy</code> (fail-closed).</li>
              <li>Deployments require completed AI review, passing tests, passing security scan, and explicit developer approval.</li>
              <li>Authenticated MongoDB and Redis-backed distributed rate limiting active.</li>
            </ul>
          </div>
        )}

        {tab === 'appearance' && (
          <div className="card">
            <h2 style={{ marginTop: 0 }}>Appearance</h2>
            <div className="grid-3">
              <div className="info-box">
                <div className="muted-note" style={{ marginBottom: 8 }}>Theme</div>
                <div className="actions">
                  <button
                    type="button"
                    className={theme === 'dark' ? '' : 'secondary'}
                    onClick={() => setTheme('dark')}
                  >
                    Dark
                  </button>
                  <button
                    type="button"
                    className={theme === 'light' ? '' : 'secondary'}
                    onClick={() => setTheme('light')}
                  >
                    Light
                  </button>
                </div>
              </div>

              <div className="info-box">
                <div className="muted-note" style={{ marginBottom: 8 }}>Font Size</div>
                <div className="actions">
                  {['sm', 'md', 'lg'].map((s) => (
                    <button
                      key={s}
                      type="button"
                      className={fontScale === s ? '' : 'secondary'}
                      onClick={() => setFontScale(s)}
                    >
                      {s.toUpperCase()}
                    </button>
                  ))}
                </div>
              </div>

              <div className="info-box">
                <div className="muted-note" style={{ marginBottom: 8 }}>Layout Density</div>
                <div className="actions">
                  {['comfortable', 'compact'].map((d) => (
                    <button
                      key={d}
                      type="button"
                      className={density === d ? '' : 'secondary'}
                      onClick={() => setDensity(d)}
                    >
                      {d}
                    </button>
                  ))}
                </div>
              </div>
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
