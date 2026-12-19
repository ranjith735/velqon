import { useEffect, useRef, useState } from 'react';

const PRIMARY_ITEMS = [
  { id: 'ai-workspace', icon: '+', label: 'New Chat' },
  { id: 'projects', icon: '◫', label: 'Projects' },
  { id: 'library', icon: '◰', label: 'Library' },
  { id: 'plugins', icon: '⚒', label: 'Plugins' },
];

const MORE_ITEMS = [
  { id: 'home', icon: '◈', label: 'Home', essential: true },
  { id: 'code-review', icon: '⟨⟩', label: 'Code Review' },
  { id: 'testing', icon: '✓', label: 'Testing & Quality' },
  { id: 'security', icon: '◎', label: 'Security Scanning' },
  { id: 'deployments', icon: '↗', label: 'Deployments' },
  { id: 'analytics', icon: '◔', label: 'Analytics' },
  { id: 'activity', icon: '⚡', label: 'Activity & Logs' },
  { id: 'settings', icon: '⚙', label: 'Settings', essential: true },
];

function formatShortTime(iso) {
  if (!iso) return '';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return '';
  return d.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
}

export default function Sidebar({
  activeNav,
  onSelectNav,
  collapsed,
  onToggleCollapse,
  mobileOpen,
  onCloseMobile,
  quotaStatus,
  onLogout,
  recentConversations = [],
  recentProjects = [],
  recentExecutions = [],
  recentLoading = false,
  recentError = '',
  onOpenConversation,
  onOpenProject,
  onOpenExecution,
}) {
  const [confirmLogout, setConfirmLogout] = useState(false);
  const [moreOpen, setMoreOpen] = useState(
    () => localStorage.getItem('velqon_sidebar_more_open') !== 'false'
  );
  const [customizing, setCustomizing] = useState(false);
  const [hiddenItems, setHiddenItems] = useState(() => {
    try {
      return JSON.parse(localStorage.getItem('velqon_sidebar_hidden') || '[]');
    } catch {
      return [];
    }
  });
  const [itemOrder, setItemOrder] = useState(() => {
    try {
      const saved = JSON.parse(localStorage.getItem('velqon_sidebar_order') || '[]');
      return Array.isArray(saved) && saved.length > 0 ? saved : MORE_ITEMS.map((i) => i.id);
    } catch {
      return MORE_ITEMS.map((i) => i.id);
    }
  });
  const sidebarRef = useRef(null);

  useEffect(() => {
    function onKeyDown(e) {
      if (e.key === 'Escape') {
        if (mobileOpen) onCloseMobile();
        if (customizing) setCustomizing(false);
        if (confirmLogout) setConfirmLogout(false);
      }
    }
    function onDocClick(e) {
      if (customizing && sidebarRef.current && !sidebarRef.current.contains(e.target)) {
        setCustomizing(false);
      }
    }
    document.addEventListener('keydown', onKeyDown);
    document.addEventListener('mousedown', onDocClick);
    return () => {
      document.removeEventListener('keydown', onKeyDown);
      document.removeEventListener('mousedown', onDocClick);
    };
  }, [mobileOpen, customizing, confirmLogout, onCloseMobile]);

  function handleNavClick(id) {
    onSelectNav(id);
    if (mobileOpen) onCloseMobile();
  }

  function toggleMore() {
    setMoreOpen((prev) => {
      const next = !prev;
      localStorage.setItem('velqon_sidebar_more_open', String(next));
      return next;
    });
  }

  function toggleHiddenItem(id) {
    const target = MORE_ITEMS.find((i) => i.id === id);
    if (target?.essential) return;
    setHiddenItems((prev) => {
      const next = prev.includes(id) ? prev.filter((x) => x !== id) : [...prev, id];
      localStorage.setItem('velqon_sidebar_hidden', JSON.stringify(next));
      return next;
    });
  }

  function moveItem(id, dir) {
    setItemOrder((prev) => {
      const allIds = MORE_ITEMS.map((i) => i.id);
      const base = [...prev.filter((x) => allIds.includes(x)), ...allIds.filter((x) => !prev.includes(x))];
      const idx = base.indexOf(id);
      const swapIdx = idx + dir;
      if (idx < 0 || swapIdx < 0 || swapIdx >= base.length) return base;
      const next = [...base];
      [next[idx], next[swapIdx]] = [next[swapIdx], next[idx]];
      localStorage.setItem('velqon_sidebar_order', JSON.stringify(next));
      return next;
    });
  }

  const orderedMoreItems = [
    ...itemOrder.map((id) => MORE_ITEMS.find((i) => i.id === id)).filter(Boolean),
    ...MORE_ITEMS.filter((i) => !itemOrder.includes(i.id)),
  ];
  const visibleMoreItems = orderedMoreItems.filter((item) => item.essential || !hiddenItems.includes(item.id));

  return (
    <>
      {mobileOpen && <div className="sidebar-backdrop" onClick={onCloseMobile} />}
      <aside ref={sidebarRef} className={`sidebar-shell ${collapsed ? 'collapsed' : ''} ${mobileOpen ? 'mobile-open' : ''}`}>
        <div className="sidebar-header">
          <div className="brand-lockup">
            <span className="brand-badge">V</span>
            {!collapsed && (
              <div>
                <div className="brand">VELQON</div>
                <div className="brand-sub">Think · Build · Deploy</div>
              </div>
            )}
          </div>
          <button
            type="button"
            className="secondary collapse-btn"
            onClick={onToggleCollapse}
            title={collapsed ? 'Expand sidebar' : 'Collapse sidebar'}
            aria-label={collapsed ? 'Expand sidebar' : 'Collapse sidebar'}
          >
            {collapsed ? '>' : '<'}
          </button>
        </div>

        <nav className="sidebar-nav" aria-label="Main navigation">
          {PRIMARY_ITEMS.map((item) => (
            <button
              key={item.id}
              type="button"
              title={collapsed ? item.label : undefined}
              className={`nav-item ${activeNav === item.id ? 'active' : ''}`}
              onClick={() => handleNavClick(item.id)}
            >
              <span className="nav-icon" aria-hidden="true">{item.icon}</span>
              {!collapsed && <span className="nav-label">{item.label}</span>}
            </button>
          ))}

          <div className="nav-divider" />

          <button
            type="button"
            className="nav-item nav-more-toggle"
            title={collapsed ? 'More' : undefined}
            onClick={toggleMore}
            aria-expanded={moreOpen}
          >
            <span className="nav-icon" aria-hidden="true">{moreOpen ? '▾' : '▸'}</span>
            {!collapsed && <span className="nav-label">More</span>}
          </button>

          {(moreOpen || collapsed) && (
            <div className="nav-more-group">
              {visibleMoreItems.map((item) => (
                <button
                  key={item.id}
                  type="button"
                  title={collapsed ? item.label : undefined}
                  className={`nav-item nav-subitem ${activeNav === item.id ? 'active' : ''}`}
                  onClick={() => handleNavClick(item.id)}
                >
                  <span className="nav-icon" aria-hidden="true">{item.icon}</span>
                  {!collapsed && <span className="nav-label">{item.label}</span>}
                </button>
              ))}

              {!collapsed && (
                <button
                  type="button"
                  className={`nav-item nav-subitem ${customizing ? 'active' : ''}`}
                  onClick={() => setCustomizing((v) => !v)}
                >
                  <span className="nav-icon" aria-hidden="true">⋮</span>
                  <span className="nav-label">Customize Sidebar</span>
                </button>
              )}

              {!collapsed && customizing && (
                <div className="sidebar-customize">
                  {orderedMoreItems.map((item) => (
                    <div key={item.id} className="customize-row" style={{ justifyContent: 'space-between' }}>
                      <label style={{ display: 'flex', alignItems: 'center', gap: 6, cursor: item.essential ? 'default' : 'pointer' }}>
                        <input
                          type="checkbox"
                          disabled={!!item.essential}
                          checked={item.essential || !hiddenItems.includes(item.id)}
                          onChange={() => toggleHiddenItem(item.id)}
                        />
                        <span>{item.label}</span>
                      </label>
                      <span className="actions" style={{ gap: 2 }}>
                        <button type="button" className="secondary btn-xs" aria-label={`Move ${item.label} up`} onClick={() => moveItem(item.id, -1)}>↑</button>
                        <button type="button" className="secondary btn-xs" aria-label={`Move ${item.label} down`} onClick={() => moveItem(item.id, 1)}>↓</button>
                      </span>
                    </div>
                  ))}
                </div>
              )}
            </div>
          )}

          {!collapsed && (
            <div className="sidebar-recent" aria-label="Recent items">
              <div className="nav-divider" />
              <div className="recent-header">
                <span>Recent</span>
              </div>

              {recentLoading && <div className="recent-state">Loading recent...</div>}
              {!recentLoading && recentError && <div className="recent-state recent-error">{recentError}</div>}

              {!recentLoading &&
                !recentError &&
                recentConversations.length === 0 &&
                recentProjects.length === 0 &&
                recentExecutions.length === 0 && (
                  <div className="recent-state">No recent activity yet.</div>
                )}

              {recentConversations.length > 0 && (
                <div className="recent-group">
                  <div className="recent-subhead">
                    <span>Conversations</span>
                    <button type="button" className="recent-see-all" onClick={() => handleNavClick('ai-workspace')}>
                      See all
                    </button>
                  </div>
                  {recentConversations.slice(0, 3).map((c) => (
                    <button
                      key={`rc-${c.id}`}
                      type="button"
                      className="recent-item"
                      title={c.title}
                      onClick={() => {
                        onOpenConversation?.(c.id);
                        if (mobileOpen) onCloseMobile();
                      }}
                    >
                      <span className="recent-icon" aria-hidden="true">⌘</span>
                      <span className="recent-title">{c.title}</span>
                      <span className="recent-time">{formatShortTime(c.updatedAt || c.createdAt)}</span>
                    </button>
                  ))}
                </div>
              )}

              {recentProjects.length > 0 && (
                <div className="recent-group">
                  <div className="recent-subhead">
                    <span>Projects</span>
                    <button type="button" className="recent-see-all" onClick={() => handleNavClick('projects')}>
                      See all
                    </button>
                  </div>
                  {recentProjects.slice(0, 3).map((p) => (
                    <button
                      key={`rp-${p.id}`}
                      type="button"
                      className="recent-item"
                      title={p.name}
                      onClick={() => {
                        onOpenProject?.(p);
                        if (mobileOpen) onCloseMobile();
                      }}
                    >
                      <span className="recent-icon" aria-hidden="true">◫</span>
                      <span className="recent-title">{p.name}</span>
                      <span className="recent-time">{formatShortTime(p.updatedAt || p.createdAt)}</span>
                    </button>
                  ))}
                </div>
              )}

              {recentExecutions.length > 0 && (
                <div className="recent-group">
                  <div className="recent-subhead">
                    <span>Executions</span>
                    <button type="button" className="recent-see-all" onClick={() => handleNavClick('activity')}>
                      See all
                    </button>
                  </div>
                  {recentExecutions.slice(0, 3).map((ex) => (
                    <button
                      key={`re-${ex.id}`}
                      type="button"
                      className="recent-item"
                      title={`${ex.name} (${ex.status})`}
                      onClick={() => {
                        onOpenExecution?.(ex);
                        if (mobileOpen) onCloseMobile();
                      }}
                    >
                      <span className="recent-icon" aria-hidden="true">⚡</span>
                      <span className="recent-title">{ex.name} · {ex.status}</span>
                      <span className="recent-time">{formatShortTime(ex.updatedAt || ex.createdAt)}</span>
                    </button>
                  ))}
                </div>
              )}
            </div>
          )}
        </nav>

        <div className="sidebar-footer">
          {!collapsed && quotaStatus && (
            <div
              className="quota-mini"
              onClick={() => handleNavClick('billing')}
              role="button"
              tabIndex={0}
              onKeyDown={(e) => e.key === 'Enter' && handleNavClick('billing')}
            >
              <div style={{ display: 'flex', justifyContent: 'space-between', fontWeight: 600 }}>
                <span>{quotaStatus.planTier} plan</span>
                <span>{quotaStatus.dailyUsed} / {quotaStatus.dailyLimit} builds today</span>
              </div>
              <div style={{ fontSize: '0.73rem', color: 'var(--muted)' }}>
                {quotaStatus.remaining} remaining · {quotaStatus.resetDisplay}
              </div>
            </div>
          )}

          {!confirmLogout ? (
            <button
              type="button"
              className="secondary logout-btn"
              title={collapsed ? 'Logout' : undefined}
              onClick={() => setConfirmLogout(true)}
            >
              <span className="nav-icon" aria-hidden="true">⎋</span>
              {!collapsed && <span>Logout</span>}
            </button>
          ) : (
            <div className="logout-confirm">
              {!collapsed && <div style={{ fontSize: '0.78rem', marginBottom: 6 }}>Confirm logout?</div>}
              <div className="actions">
                <button
                  type="button"
                  className="danger-btn"
                  onClick={() => {
                    setConfirmLogout(false);
                    onLogout();
                  }}
                >
                  {collapsed ? '✓' : 'Yes'}
                </button>
                <button type="button" className="secondary" onClick={() => setConfirmLogout(false)}>
                  {collapsed ? '✕' : 'Cancel'}
                </button>
              </div>
            </div>
          )}
        </div>
      </aside>
    </>
  );
}
