import { useEffect, useState } from 'react';
import CodeExplorer from './CodeExplorer.jsx';
import AnalyticsPanel from './components/AnalyticsPanel.jsx';
import AuthLanding from './components/AuthLanding.jsx';
import ContextAndRepairPanel from './components/ContextAndRepairPanel.jsx';
import ConversationsPanel from './components/ConversationsPanel.jsx';
import DeliverableReport from './components/DeliverableReport.jsx';
import PageHeader from './components/PageHeader.jsx';
import SettingsPanel from './components/SettingsPanel.jsx';
import Sidebar from './components/Sidebar.jsx';
import ToolCenterPanel from './components/ToolCenterPanel.jsx';

const PAGE_META = {
  home: { title: 'Home', subtitle: 'One Prompt. Complete Delivery.' },
  projects: { title: 'Projects', subtitle: 'Manage your development projects' },
  'ai-workspace': { title: 'New Chat', subtitle: 'Review and continue previous sessions' },
  library: { title: 'Library', subtitle: 'Browse generated project artifacts and exports' },
  plugins: { title: 'Plugins', subtitle: 'Connect external tools and services' },
  'code-review': { title: 'Code Review', subtitle: 'Inspect generated files, quality review and security' },
  testing: { title: 'Testing & Quality', subtitle: 'Inspect builds, tests, dependencies and database' },
  security: { title: 'Security Scanning', subtitle: 'Run static secret and vulnerability checks' },
  deployments: { title: 'Deployments', subtitle: 'Manage releases and environments' },
  analytics: { title: 'Analytics', subtitle: 'Measured builds, tests, coverage and usage' },
  activity: { title: 'Activity & Logs', subtitle: 'Monitor live SSE events, context and prompt logs' },
  settings: { title: 'Settings', subtitle: 'Manage your account and preferences' },
};

const API_BASE = import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080';

const SAMPLE_REQUIREMENT =
  'Build a Java 21 Maven shopping cart service with Item(id, name, price, quantity), CartService supporting addItem, removeItem, updateQuantity, applyDiscountPercent, and getTotal, plus JUnit 5 unit tests covering edge cases.';

const AGENT_STAGES = [
  { key: 'ANALYZING', label: 'Architect', desc: 'Requirements and architecture' },
  { key: 'GENERATING', label: 'Developer', desc: 'Code generation and implementation' },
  { key: 'TESTING', label: 'Tester', desc: 'Unit, integration and E2E testing' },
  { key: 'DEBUGGING', label: 'Debugger', desc: 'Failure analysis and fixes' },
  { key: 'REVIEWING', label: 'Reviewer', desc: 'Code quality and security review' },
  { key: 'DEPLOYING', label: 'Deployment Agent', desc: 'Production deployment' },
];

export default function App() {
  const [theme, setTheme] = useState(() => localStorage.getItem('velqon_theme') || 'dark');
  const [fontScale, setFontScale] = useState(() => localStorage.getItem('velqon_font_scale') || 'md');
  const [density, setDensity] = useState(() => localStorage.getItem('velqon_density') || 'comfortable');
  const [token, setToken] = useState(() => sessionStorage.getItem('velqon_token') || '');
  const [user, setUser] = useState(null);
  const [authMode, setAuthMode] = useState('login');
  const [username, setUsername] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');

  const [projects, setProjects] = useState([]);
  const [name, setName] = useState('shopping-cart-service');
  const [requirement, setRequirement] = useState(SAMPLE_REQUIREMENT);
  const [project, setProject] = useState(null);
  const [inspectedId, setInspectedId] = useState(null);
  const [approved, setApproved] = useState(false);
  const [loading, setLoading] = useState('');
  const [currentStage, setCurrentStage] = useState('');
  const [error, setError] = useState('');
  const [events, setEvents] = useState([]);
  const [modelConfig, setModelConfig] = useState(null);
  const [execTab, setExecTab] = useState('progress');
  const [taskScope, setTaskScope] = useState('full-stack');
  const [orchestrationMode, setOrchestrationMode] = useState('single');
  const [projectLogs, setProjectLogs] = useState([]);
  const [previewStatus, setPreviewStatus] = useState(null);
  const [previewNonce, setPreviewNonce] = useState(0);
  const [activeNav, setActiveNav] = useState('home');
  const [newChatSignal, setNewChatSignal] = useState(0);
  const [selectedConversationId, setSelectedConversationId] = useState(null);
  const [recentConversations, setRecentConversations] = useState([]);
  const [recentLoading, setRecentLoading] = useState(false);
  const [recentError, setRecentError] = useState('');
  const [settingsTab, setSettingsTab] = useState('account');
  const [sidebarCollapsed, setSidebarCollapsed] = useState(
    () => localStorage.getItem('velqon_sidebar_collapsed') === 'true'
  );
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false);
  const [quotaStatus, setQuotaStatus] = useState(null);
  const [toolCatalog, setToolCatalog] = useState([]);
  const [depAnalysis, setDepAnalysis] = useState(null);
  const [dbReport, setDbReport] = useState(null);
  const [checkoutMessage, setCheckoutMessage] = useState('');
  const [selectedProvider, setSelectedProvider] = useState('');
  const [selectedModel, setSelectedModel] = useState('');

  useEffect(() => {
    document.documentElement.setAttribute('data-theme', theme);
    localStorage.setItem('velqon_theme', theme);
  }, [theme]);

  useEffect(() => {
    document.documentElement.setAttribute('data-font', fontScale);
    localStorage.setItem('velqon_font_scale', fontScale);
  }, [fontScale]);

  useEffect(() => {
    document.documentElement.setAttribute('data-density', density);
    localStorage.setItem('velqon_density', density);
  }, [density]);

  async function parseJsonSafe(res) {
    const text = await res.text();
    if (!text) return {};
    try {
      return JSON.parse(text);
    } catch {
      return { error: text };
    }
  }

  function refreshRecentConversations() {
    if (!token) return;
    setRecentLoading(true);
    setRecentError('');
    fetch(`${API_BASE}/api/conversations?archived=false&page=0&size=5`, {
      headers: { Authorization: `Bearer ${token}` },
    })
      .then((res) => (res.ok ? res.json() : Promise.reject(new Error(`Recent load failed (${res.status})`))))
      .then((data) => setRecentConversations(data.items || []))
      .catch((err) => setRecentError(err.message || 'Unable to load recent history'))
      .finally(() => setRecentLoading(false));
  }

  function refreshUserAndHistory(activeId = null) {
    if (!token) return;
    fetch(`${API_BASE}/api/auth/me`, { headers: { Authorization: `Bearer ${token}` } })
      .then((res) => (res.ok ? res.json() : Promise.reject()))
      .then(setUser)
      .catch(() => {
        sessionStorage.removeItem('velqon_token');
        localStorage.removeItem('velqon_token');
        setToken('');
      });

    fetch(`${API_BASE}/api/projects/models`, { headers: { Authorization: `Bearer ${token}` } })
      .then((res) => (res.ok ? res.json() : null))
      .then((cfg) => cfg && setModelConfig(cfg))
      .catch(() => {});

    fetch(`${API_BASE}/api/subscription/status`, { headers: { Authorization: `Bearer ${token}` } })
      .then((res) => (res.ok ? res.json() : null))
      .then((qs) => qs && setQuotaStatus(qs))
      .catch(() => {});

    fetch(`${API_BASE}/api/tools/catalog`, { headers: { Authorization: `Bearer ${token}` } })
      .then((res) => (res.ok ? res.json() : []))
      .then(setToolCatalog)
      .catch(() => {});

    fetch(`${API_BASE}/api/projects`, { headers: { Authorization: `Bearer ${token}` } })
      .then((res) => (res.ok ? res.json() : []))
      .then((list) => {
        setProjects(list);
        const savedId = activeId || localStorage.getItem('velqon_active_project');
        if (savedId) {
          const found = list.find((p) => p.id === savedId);
          if (found) setProject(found);
        }
      })
      .catch(() => {});

    refreshRecentConversations();
  }

  useEffect(() => {
    if (!token) {
      setUser(null);
      setProjects([]);
      return;
    }
    refreshUserAndHistory();
  }, [token]);

  async function handleAuth(e) {
    e.preventDefault();
    setError('');
    const endpoint = authMode === 'register' ? '/api/auth/register' : '/api/auth/login';
    const body = authMode === 'register' ? { username, email, password } : { username, password };
    try {
      const res = await fetch(`${API_BASE}${endpoint}`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(body),
      });
      const data = await parseJsonSafe(res);
      if (!res.ok) throw new Error(data.error || `Authentication failed (${res.status})`);
      sessionStorage.setItem('velqon_token', data.token);
      localStorage.removeItem('velqon_token');
      setToken(data.token);
    } catch (err) {
      setError(err.message);
    }
  }

  function logout() {
    sessionStorage.removeItem('velqon_token');
    localStorage.removeItem('velqon_token');
    localStorage.removeItem('velqon_active_project');
    setToken('');
    setUser(null);
    setProject(null);
    setProjects([]);
  }

  function openProject(proj) {
    setProject(proj);
    setInspectedId(null);
    setApproved(false);
    setError('');
    localStorage.setItem('velqon_active_project', proj.id);
  }

  function startNewProject() {
    setProject(null);
    setInspectedId(null);
    setApproved(false);
    setEvents([]);
    setCurrentStage('');
    setError('');
    localStorage.removeItem('velqon_active_project');
  }

  async function callApi(path, method = 'POST', body = null) {
    setError('');
    setLoading(path);
    try {
      const res = await fetch(`${API_BASE}${path}`, {
        method,
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bearer ${token}`,
        },
        body: body ? JSON.stringify(body) : undefined,
      });
      const data = await parseJsonSafe(res);
      if (res.status === 402 || data.code === 'DAILY_QUOTA_EXCEEDED') {
        refreshUserAndHistory();
        setSettingsTab('billing');
        setActiveNav('settings');
        throw new Error(data.error || 'Daily free usage completed.');
      }
      if (!res.ok) throw new Error(data.error || `Request failed (${res.status})`);
      setProject(data);
      localStorage.setItem('velqon_active_project', data.id);
      refreshUserAndHistory(data.id);
      return data;
    } catch (err) {
      setError(err.message);
      return null;
    } finally {
      setLoading('');
    }
  }

  function subscribeSse(projectId) {
    const controller = new AbortController();
    const handleSseEvent = (phase, rawData) => {
      if (!rawData) return;
      let data;
      try {
        data = JSON.parse(rawData);
      } catch {
        return;
      }
      const eventPhase = phase || data.phase;
      setCurrentStage(eventPhase);
      setEvents((prev) => [...prev, `[${data.phase}] ${data.message}`]);
      if (['SOLUTION_STARTED', 'SOLUTION_COMPLETED', 'SOLUTION_FAILED'].includes(eventPhase)) {
        fetch(`${API_BASE}/api/projects/${projectId}/status`, {
          headers: { Authorization: `Bearer ${token}` },
        })
          .then((r) => (r.ok ? r.json() : null))
          .then((p) => p && setProject(p));
      }
      if (
        ['MULTI_PIPELINE_COMPLETED', 'READY_FOR_REVIEW', 'COMPLETED_WITH_TEST_FAILURES', 'FAILED'].includes(
          eventPhase
        )
      ) {
        controller.abort();
        setLoading('');
        callApi(`/api/projects/${projectId}/status`, 'GET');
        fetch(`${API_BASE}/api/projects/${projectId}/preview/status`, {
          credentials: 'include',
          headers: { Authorization: `Bearer ${token}` },
        })
          .then((r) => (r.ok ? r.json() : null))
          .then((st) => st && setPreviewStatus(st))
          .catch(() => {});
      }
    };

    (async () => {
      try {
        const res = await fetch(`${API_BASE}/api/projects/${projectId}/events`, {
          headers: { Authorization: `Bearer ${token}`, Accept: 'text/event-stream' },
          signal: controller.signal,
        });
        if (!res.ok || !res.body) {
          if (res.status === 401 || res.status === 403) {
            logout();
          }
          setLoading('');
          return;
        }
        const reader = res.body.getReader();
        const decoder = new TextDecoder();
        let buffer = '';
        while (true) {
          const { value, done } = await reader.read();
          if (done) break;
          buffer += decoder.decode(value, { stream: true });
          const frames = buffer.split(/\r?\n\r?\n/);
          buffer = frames.pop() || '';
          for (const frame of frames) {
            let evName = '';
            const dataLines = [];
            for (const line of frame.split(/\r?\n/)) {
              if (line.startsWith('event:')) evName = line.slice(6).trim();
              else if (line.startsWith('data:')) dataLines.push(line.slice(5).trim());
            }
            if (dataLines.length > 0) {
              handleSseEvent(evName, dataLines.join('\n'));
            }
          }
        }
      } catch (err) {
        if (err.name !== 'AbortError') {
          setLoading('');
        }
      }
    })();

    return { close: () => controller.abort() };
  }

  async function handleGenerateMultipleSolutions(e) {
    e.preventDefault();
    if (loading) return;
    setError('');
    setEvents([]);
    setProjectLogs([]);
    setApproved(false);
    setInspectedId(null);
    setCurrentStage('QUEUED');
    setLoading(orchestrationMode);

    const effectiveReq =
      taskScope === 'full-stack'
        ? requirement
        : `[Task Scope: ${taskScope}] ${requirement}`;

    try {
      const created = await fetch(`${API_BASE}/api/projects`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
        body: JSON.stringify({
          name,
          requirement: effectiveReq,
          provider: selectedProvider || undefined,
          model: selectedModel || undefined,
        }),
      });
      const proj = await parseJsonSafe(created);
      if (!created.ok) throw new Error(proj.error || `Create failed (${created.status})`);
      setProject(proj);
      localStorage.setItem('velqon_active_project', proj.id);

      const es = subscribeSse(proj.id);
      const endpoint = orchestrationMode === 'single' ? 'run-async' : 'run-multi';
      const res = await fetch(`${API_BASE}/api/projects/${proj.id}/${endpoint}`, {
        method: 'POST',
        headers: { Authorization: `Bearer ${token}` },
      });
      if (!res.ok) {
        es.close();
        const data = await parseJsonSafe(res);
        if (data.code === 'DAILY_QUOTA_EXCEEDED') {
          refreshUserAndHistory();
          setSettingsTab('billing');
          setActiveNav('settings');
        }
        throw new Error(data.error || `Build start failed (${res.status})`);
      }
      refreshUserAndHistory(proj.id);
    } catch (err) {
      setError(err.message);
      setLoading('');
    }
  }

  async function fetchProjectLogs() {
    if (!project || !token) return;
    try {
      const res = await fetch(`${API_BASE}/api/projects/${project.id}/logs`, {
        headers: { Authorization: `Bearer ${token}` },
      });
      if (res.ok) {
        const data = await res.json();
        setProjectLogs(Array.isArray(data) ? data : []);
      }
    } catch {
      // keep existing logs on network error
    }
  }

  async function handlePreviewAction(action) {
    if (!project || !token) return;
    setError('');
    setLoading(`preview-${action}`);
    try {
      const method = action === 'status' ? 'GET' : 'POST';
      const res = await fetch(`${API_BASE}/api/projects/${project.id}/preview/${action}`, {
        method,
        credentials: 'include',
        headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
      });
      const data = await parseJsonSafe(res);
      if (!res.ok) throw new Error(data.error || `Preview ${action} failed (${res.status})`);
      if (action === 'stop') {
        setPreviewStatus({ projectId: project.id, running: false, healthy: false, mode: 'STOPPED', logs: '', error: '' });
      } else {
        setPreviewStatus(data);
        setPreviewNonce((n) => n + 1);
      }
    } catch (err) {
      setError(err.message);
    } finally {
      setLoading('');
    }
  }

  async function retryFailedSolution(solutionId) {
    if (!project || loading) return;
    setError('');
    setLoading(`retry-${solutionId}`);
    const es = subscribeSse(project.id);
    try {
      const res = await fetch(
        `${API_BASE}/api/projects/${project.id}/solutions/${solutionId}/retry`,
        { method: 'POST', headers: { Authorization: `Bearer ${token}` } }
      );
      if (!res.ok) {
        es.close();
        const data = await parseJsonSafe(res);
        throw new Error(data.error || `Retry failed (${res.status})`);
      }
    } catch (err) {
      setError(err.message);
      setLoading('');
    }
  }

  async function runAsyncPipeline() {
    if (!project || loading) return;
    setError('');
    setEvents([]);
    setLoading('async');
    const es = subscribeSse(project.id);
    try {
      const res = await fetch(`${API_BASE}/api/projects/${project.id}/run-async`, {
        method: 'POST',
        headers: { Authorization: `Bearer ${token}` },
      });
      if (!res.ok) {
        es.close();
        const data = await parseJsonSafe(res);
        throw new Error(data.error || `Async start failed (${res.status})`);
      }
    } catch (err) {
      setError(err.message);
      setLoading('');
    }
  }

  const solutions = project?.solutions || [];
  const normalizedStage =
    currentStage === 'DOCUMENTING'
      ? 'GENERATING'
      : currentStage === 'RETESTING' || currentStage === 'REPAIR_RESOLVED' || currentStage === 'REPAIR_FAILED'
      ? 'DEBUGGING'
      : currentStage === 'SECURITY_SCANNING' || currentStage === 'PREVIEW_STARTING' || currentStage === 'PREVIEW_READY'
      ? 'REVIEWING'
      : currentStage;
  const stageIdx = AGENT_STAGES.findIndex((s) => s.key === normalizedStage);

  function getAgentState(idx, key) {
    if (project?.status === 'DEPLOYED') return 'Completed';
    if (key === 'DEPLOYING') {
      if (project?.status === 'READY_FOR_REVIEW' || (project?.testsPassed && project?.securityScanPassed)) {
        return 'Needs approval';
      }
      if (loading && currentStage === 'DEPLOYING') return 'Running';
      return 'Waiting';
    }
    if (project?.status === 'FAILED' && stageIdx === idx) return 'Failed';
    if (loading && stageIdx === idx) return 'Running';
    if (loading && stageIdx > idx) return 'Completed';
    if (!loading && project?.files?.length > 0) {
      if (key === 'ANALYZING' || key === 'GENERATING') return 'Completed';
      if (key === 'TESTING') return project.testsPassed ? 'Completed' : 'Failed';
      if (key === 'DEBUGGING') {
        if ((project.debugAttempts || 0) > 0) {
          return project.testsPassed ? `Repaired (${project.debugAttempts})` : `Failed (${project.debugAttempts})`;
        }
        return project.testsPassed ? 'Skipped (no errors)' : 'Waiting';
      }
      if (key === 'REVIEWING') return project.securityScanPassed ? 'Completed' : 'Waiting';
    }
    return 'Waiting';
  }

  const activeSolution =
    solutions.find((s) => s.solutionId === (inspectedId || project?.selectedSolutionId)) || null;
  const explorerTarget = activeSolution || project;
  const explorerDownloadPath = activeSolution
    ? `/api/projects/${project.id}/solutions/${activeSolution.solutionId}/download`
    : project
    ? `/api/projects/${project.id}/download`
    : null;

  async function handleDownloadZip() {
    if (!explorerDownloadPath || !token) return;
    setError('');
    try {
      const res = await fetch(`${API_BASE}${explorerDownloadPath}`, {
        headers: { Authorization: `Bearer ${token}` },
      });
      if (!res.ok) throw new Error(`Download failed (${res.status})`);
      const blob = await res.blob();
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = `velqon-${project.id}${activeSolution ? `-${activeSolution.solutionId}` : ''}.zip`;
      document.body.appendChild(a);
      a.click();
      a.remove();
      URL.revokeObjectURL(url);
    } catch (err) {
      setError(err.message);
    }
  }

  if (!token) {
    return (
      <AuthLanding
        authMode={authMode}
        setAuthMode={setAuthMode}
        username={username}
        setUsername={setUsername}
        email={email}
        setEmail={setEmail}
        password={password}
        setPassword={setPassword}
        error={error}
        onSubmit={handleAuth}
        theme={theme}
        onToggleTheme={() => setTheme(theme === 'dark' ? 'light' : 'dark')}
      />
    );
  }

  function toggleSidebarCollapse() {
    setSidebarCollapsed((prev) => {
      const next = !prev;
      localStorage.setItem('velqon_sidebar_collapsed', String(next));
      return next;
    });
  }

  function handleSelectNav(navId) {
    if (navId === 'billing') {
      setSettingsTab('billing');
      setActiveNav('settings');
      return;
    }
    if (navId === 'ai-workspace') {
      setSelectedConversationId(null);
      setNewChatSignal((s) => s + 1);
    }
    setActiveNav(navId);
  }

  const recentProjects = [...projects]
    .sort((a, b) => new Date(b.updatedAt || b.createdAt || 0) - new Date(a.updatedAt || a.createdAt || 0))
    .slice(0, 3);
  const recentExecutions = [...projects]
    .filter((p) => p.status !== 'CREATED' || p.executionContext?.taskId || (p.solutions && p.solutions.length > 0))
    .sort((a, b) => new Date(b.updatedAt || b.createdAt || 0) - new Date(a.updatedAt || a.createdAt || 0))
    .slice(0, 3);

  async function handleAnalyzeDatabase() {
    if (!project) return;
    setError('');
    setLoading('database');
    try {
      const res = await fetch(`${API_BASE}/api/tools/projects/${project.id}/analyze-database`, {
        method: 'POST',
        headers: { Authorization: `Bearer ${token}` },
      });
      const data = await parseJsonSafe(res);
      if (!res.ok) throw new Error(data.error || `Database analysis failed (${res.status})`);
      setDbReport(data);
    } catch (err) {
      setError(err.message);
    } finally {
      setLoading('');
    }
  }

  async function handleChatSend(message, attachedFiles, provider, model) {
    if (!project) return false;
    setError('');
    setLoading('chat');
    try {
      const res = await fetch(`${API_BASE}/api/projects/${project.id}/chat`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
        body: JSON.stringify({ message, attachedFiles, provider, model }),
      });
      const data = await parseJsonSafe(res);
      if (res.status === 402 || data.code === 'DAILY_QUOTA_EXCEEDED') {
        refreshUserAndHistory();
        setSettingsTab('billing');
        setActiveNav('settings');
        throw new Error(data.error || 'Daily free usage completed.');
      }
      if (!res.ok) throw new Error(data.error || `Chat failed (${res.status})`);
      setProject(data);
      refreshUserAndHistory(data.id);
      return true;
    } catch (err) {
      setError(err.message);
      return false;
    } finally {
      setLoading('');
    }
  }

  async function handleAnalyzeDeps() {
    if (!project) return;
    setError('');
    setLoading('deps');
    try {
      const res = await fetch(`${API_BASE}/api/tools/projects/${project.id}/analyze-dependencies`, {
        method: 'POST',
        headers: { Authorization: `Bearer ${token}` },
      });
      const data = await parseJsonSafe(res);
      if (!res.ok) throw new Error(data.error || `Analysis failed (${res.status})`);
      setDepAnalysis(data);
    } catch (err) {
      setError(err.message);
    } finally {
      setLoading('');
    }
  }

  async function handleCheckout(planTier, billingCycle) {
    setCheckoutMessage('');
    try {
      const res = await fetch(`${API_BASE}/api/subscription/checkout`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
        body: JSON.stringify({ planTier, billingCycle }),
      });
      const data = await parseJsonSafe(res);
      setCheckoutMessage(data.error || 'Checkout initiated.');
    } catch (err) {
      setCheckoutMessage(err.message);
    }
  }

  return (
    <div className={`layout-v2 ${sidebarCollapsed ? 'sidebar-collapsed' : ''}`}>
      <Sidebar
        activeNav={activeNav}
        onSelectNav={handleSelectNav}
        collapsed={sidebarCollapsed}
        onToggleCollapse={toggleSidebarCollapse}
        mobileOpen={mobileMenuOpen}
        onCloseMobile={() => setMobileMenuOpen(false)}
        quotaStatus={quotaStatus}
        onLogout={logout}
        recentConversations={recentConversations}
        recentProjects={recentProjects}
        recentExecutions={recentExecutions}
        recentLoading={recentLoading}
        recentError={recentError}
        onOpenConversation={(convId) => {
          setSelectedConversationId(convId);
          setActiveNav('ai-workspace');
        }}
        onOpenProject={(proj) => {
          openProject(proj);
          setActiveNav('home');
        }}
        onOpenExecution={(proj) => {
          openProject(proj);
          setActiveNav('activity');
          fetch(`${API_BASE}/api/projects/${proj.id}/logs`, {
            headers: { Authorization: `Bearer ${token}` },
          })
            .then((r) => (r.ok ? r.json() : []))
            .then((data) => setProjectLogs(Array.isArray(data) ? data : []))
            .catch(() => {});
        }}
      />

      <main className="main">
        <div className="topbar">
          <div className="actions">
            <button
              type="button"
              className="secondary mobile-menu-btn"
              onClick={() => setMobileMenuOpen(true)}
              aria-label="Open navigation"
            >
              ☰
            </button>
            <div>
              <strong>{project ? project.name : 'VELQON Workspace'}</strong>
              {project && (
                <span className="badge" style={{ marginLeft: 8 }}>
                  {project.status}
                </span>
              )}
            </div>
          </div>
          <div className="actions">
            {modelConfig && (
              <span className="badge">
                {selectedProvider || modelConfig.provider}: {selectedModel || modelConfig.activeModel}
              </span>
            )}
            {user && (
              <span className="badge">{user.username}</span>
            )}
          </div>
        </div>

        {error && (
          <div className="error">
            <div>{error}</div>
            {error.includes('RECITATION') && (
              <div style={{ marginTop: 6, fontSize: '0.84rem', color: 'var(--muted)' }}>
                Provider block: Gemini returned <code>finishReason=RECITATION</code> for this generation prompt. Configure an active fallback provider/model in Settings → Models or rephrase the prompt.
              </div>
            )}
            {error.includes('credit balance') && (
              <div style={{ marginTop: 6, fontSize: '0.84rem', color: 'var(--muted)' }}>
                Provider billing limit: The configured fallback provider reported insufficient credits.
              </div>
            )}
          </div>
        )}

        <PageHeader
          title={(PAGE_META[activeNav] || PAGE_META.home).title}
          subtitle={(PAGE_META[activeNav] || PAGE_META.home).subtitle}
        />

        {activeNav === 'ai-workspace' && (
          <ConversationsPanel
            apiBase={API_BASE}
            token={token}
            project={project}
            newChatSignal={newChatSignal}
            selectedConversationId={selectedConversationId}
            onConversationSaved={refreshRecentConversations}
            onQuotaExceeded={() => {
              refreshUserAndHistory();
              setSettingsTab('billing');
              setActiveNav('settings');
            }}
          />
        )}

        {activeNav === 'projects' && (
          <div className="card">
            <div className="actions" style={{ justifyContent: 'space-between', marginBottom: 14 }}>
              <span className="muted-note">{projects.length} persisted project(s)</span>
              <button
                type="button"
                className="primary-cta"
                onClick={() => {
                  startNewProject();
                  setActiveNav('home');
                }}
              >
                + New Project
              </button>
            </div>
            {projects.length === 0 ? (
              <p className="muted-note">No projects yet. Start one from Home.</p>
            ) : (
              <table className="compare">
                <thead>
                  <tr>
                    <th>Name</th>
                    <th>Status</th>
                    <th>Solutions</th>
                    <th>Tests</th>
                    <th>Security</th>
                    <th>Action</th>
                  </tr>
                </thead>
                <tbody>
                  {projects.map((p) => (
                    <tr key={p.id}>
                      <td><strong>{p.name}</strong></td>
                      <td><span className="badge">{p.status}</span></td>
                      <td>{p.solutions?.length || 0}</td>
                      <td>{p.testsPassed ? 'Passed' : 'Not Passed'}</td>
                      <td>{p.securityScanPassed ? 'Clean' : 'Pending'}</td>
                      <td>
                        <button
                          type="button"
                          className={project?.id === p.id ? '' : 'secondary'}
                          onClick={() => {
                            openProject(p);
                            setActiveNav('home');
                          }}
                        >
                          {project?.id === p.id ? 'Active' : 'Open'}
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </div>
        )}

        {activeNav === 'code-review' && (
          <div className="stack">
            {solutions.length > 0 && (
              <div className="card" style={{ padding: '12px 16px' }}>
                <div className="actions" style={{ justifyContent: 'space-between' }}>
                  <strong>Solution Artifacts</strong>
                  <div className="actions">
                    {solutions.map((s) => (
                      <button
                        key={s.solutionId}
                        type="button"
                        className={(inspectedId || project?.selectedSolutionId) === s.solutionId ? '' : 'secondary'}
                        onClick={() => setInspectedId(s.solutionId)}
                      >
                        {s.label}
                      </button>
                    ))}
                  </div>
                </div>
              </div>
            )}
            {explorerTarget && (explorerTarget.files?.length > 0 || explorerTarget.analysisJson) ? (
              <CodeExplorer
                title={`Artifacts — ${explorerTarget.label || explorerTarget.name}`}
                files={explorerTarget.files || []}
                documentationMarkdown={explorerTarget.documentationMarkdown}
                aiReviewJson={explorerTarget.aiReviewJson}
                analysisJson={project?.analysisJson}
                onDownload={explorerDownloadPath ? handleDownloadZip : null}
              />
            ) : (
              <div className="card">
                <p className="muted-note" style={{ margin: 0 }}>
                  No generated files yet. Start a build from Home to inspect code, AI review, and security results.
                </p>
              </div>
            )}
          </div>
        )}

        {activeNav === 'analytics' && (
          <AnalyticsPanel projects={projects} quotaStatus={quotaStatus} user={user} />
        )}

        {(activeNav === 'testing' || activeNav === 'plugins') && (
          <ToolCenterPanel
            mode={activeNav === 'testing' ? 'testing' : 'integrations'}
            catalog={toolCatalog}
            project={project}
            loading={loading}
            depAnalysis={depAnalysis}
            dbReport={dbReport}
            onRunSecurityScan={() => callApi(`/api/projects/${project.id}/security-scan`)}
            onAnalyzeDeps={handleAnalyzeDeps}
            onAnalyzeDatabase={handleAnalyzeDatabase}
            onRunTests={() => callApi(`/api/projects/${project.id}/tests`)}
          />
        )}

        {activeNav === 'library' && (
          <div className="stack">
            <div className="card">
              <div className="actions" style={{ justifyContent: 'space-between', marginBottom: 10 }}>
                <h2 className="section-title" style={{ margin: 0 }}>Generated Project Artifacts</h2>
                {explorerDownloadPath && (
                  <button type="button" onClick={handleDownloadZip}>
                    Download Active ZIP
                  </button>
                )}
              </div>
              {projects.filter((p) => p.files?.length > 0 || p.solutions?.length > 0).length === 0 ? (
                <p className="muted-note">No generated artifacts yet. Run a build from Home to populate your library.</p>
              ) : (
                <div className="actions" style={{ flexWrap: 'wrap' }}>
                  {projects
                    .filter((p) => p.files?.length > 0 || p.solutions?.length > 0)
                    .map((p) => (
                      <button
                        key={p.id}
                        type="button"
                        className={project?.id === p.id ? '' : 'secondary'}
                        onClick={() => openProject(p)}
                      >
                        {p.name} ({p.files?.length || 0} files)
                      </button>
                    ))}
                </div>
              )}
            </div>
            {explorerTarget && (explorerTarget.files?.length > 0 || explorerTarget.analysisJson) && (
              <CodeExplorer
                title={`Library — ${explorerTarget.label || explorerTarget.name}`}
                files={explorerTarget.files || []}
                documentationMarkdown={explorerTarget.documentationMarkdown}
                aiReviewJson={explorerTarget.aiReviewJson}
                analysisJson={project?.analysisJson}
                onDownload={explorerDownloadPath ? handleDownloadZip : null}
              />
            )}
          </div>
        )}

        {activeNav === 'security' && (
          <div className="card">
            <div className="actions" style={{ justifyContent: 'space-between', marginBottom: 12 }}>
              <div>
                <h2 className="section-title" style={{ margin: 0 }}>Static Security Scan</h2>
                <span className="muted-note">
                  {project
                    ? `Active project: ${project.name} · Status: ${project.securityScanPassed ? 'Clean' : 'Pending / Findings'}`
                    : 'Select a project in Projects or Home to run security scanning.'}
                </span>
              </div>
              {project && (
                <button
                  type="button"
                  onClick={() => callApi(`/api/projects/${project.id}/security-scan`)}
                  disabled={!!loading || !project.files?.length}
                >
                  Run Security Scan
                </button>
              )}
            </div>
            {project && (
              <div className="stack">
                <span className={`badge ${project.securityScanPassed ? 'ok' : ''}`}>
                  {project.securityScanPassed ? 'No secrets or dangerous APIs detected' : `${project.securityFindings?.length || 0} finding(s)`}
                </span>
                {(project.securityFindings || []).length > 0 && (
                  <ul className="clean-list">
                    {project.securityFindings.map((f, idx) => (
                      <li key={idx}>{f}</li>
                    ))}
                  </ul>
                )}
              </div>
            )}
          </div>
        )}

        {activeNav === 'activity' && (
          <div className="stack">
            <div className="card">
              <div className="actions" style={{ justifyContent: 'space-between', marginBottom: 10 }}>
                <h2 className="section-title" style={{ margin: 0 }}>SSE Stream &amp; Prompt Logs</h2>
                <button
                  type="button"
                  className="secondary"
                  onClick={fetchProjectLogs}
                  disabled={!project}
                >
                  Refresh Logs
                </button>
              </div>
              <div className="terminal-output">
                {projectLogs.length > 0
                  ? projectLogs
                      .map(
                        (l) =>
                          `[${l.phase || 'LOG'}] ${l.createdAt || ''} · ${l.inputTokens || 0}+${l.outputTokens || 0} tokens · ${l.latencyMs || 0}ms`
                      )
                      .join('\n')
                  : events.length > 0
                  ? events.join('\n')
                  : 'No activity events or logs recorded in this session yet.'}
              </div>
            </div>
            <ContextAndRepairPanel
              executionContext={project?.executionContext}
              modelConfig={modelConfig}
            />
          </div>
        )}

        {activeNav === 'deployments' && (
          <div className="stack">
            <DeliverableReport
              project={project}
              deliverable={project?.executionContext?.deliverable}
              onDownload={explorerDownloadPath ? handleDownloadZip : null}
            />
            {project && (
              <div className="card">
                <h2 style={{ marginTop: 0 }}>Developer Review &amp; Deployment Gate</h2>
                <p style={{ fontSize: '0.9rem' }}>
                  <strong>Selected:</strong> <code>{project.selectedSolutionId || 'single-pipeline'}</code> |{' '}
                  <strong>Tests:</strong> {project.testsPassed ? 'Passed' : 'Not Passed'} |{' '}
                  <strong>Security:</strong> {project.securityScanPassed ? 'Passed' : 'Not Passed'}
                </p>
                <div className="checkbox-row">
                  <input
                    id="review-approve"
                    type="checkbox"
                    checked={approved}
                    onChange={(e) => setApproved(e.target.checked)}
                  />
                  <label htmlFor="review-approve">
                    Developer Review Checkpoint: I have reviewed the selected solution, tests, and security scan.
                  </label>
                  <button
                    className="success"
                    onClick={() => callApi(`/api/projects/${project.id}/deploy`, 'POST', { approved })}
                    disabled={!!loading || !approved || !project.testsPassed || !project.securityScanPassed}
                  >
                    Approve &amp; Deploy
                  </button>
                </div>
                {project.deploymentSummary && (
                  <p style={{ color: '#22c55e', marginTop: 10 }}>{project.deploymentSummary}</p>
                )}
              </div>
            )}
          </div>
        )}

        {activeNav === 'settings' && (
          <SettingsPanel
            user={user}
            modelConfig={modelConfig}
            selectedProvider={selectedProvider}
            setSelectedProvider={setSelectedProvider}
            selectedModel={selectedModel}
            setSelectedModel={setSelectedModel}
            quotaStatus={quotaStatus}
            onCheckout={handleCheckout}
            checkoutMessage={checkoutMessage}
            projects={projects}
            toolCatalog={toolCatalog}
            theme={theme}
            setTheme={setTheme}
            fontScale={fontScale}
            setFontScale={setFontScale}
            density={density}
            setDensity={setDensity}
            onOpenConversations={() => setActiveNav('ai-workspace')}
            onLogout={logout}
            initialTab={settingsTab}
          />
        )}

        {activeNav === 'home' && (
          <div className="stack">
            <div className="insights-strip">
              <div className="insight-stat">
                <div className="insight-label">Active Project</div>
                <div className="insight-value">{project ? project.name : 'None selected'}</div>
              </div>
              <div className="insight-stat">
                <div className="insight-label">Builds</div>
                <div className="insight-value">{project ? (project.builds?.length || 0) : projects.length}</div>
              </div>
              <div className="insight-stat">
                <div className="insight-label">Test Results</div>
                <div className="insight-value">
                  {project ? (project.testExecutionStatus || (project.testsPassed ? 'PASSED' : 'NOT_RUN')) : 'Waiting'}
                </div>
              </div>
              <div className="insight-stat">
                <div className="insight-label">Deployment Status</div>
                <div className="insight-value">{project ? project.status : 'Idle'}</div>
              </div>
            </div>

            <form className="card" onSubmit={handleGenerateMultipleSolutions}>
              <h2 className="prompt-hero-title">Big Impact</h2>
              <p className="prompt-hero-sub">
                Describe your idea. VELQON’s AI workforce will plan, build, test, and verify it.
              </p>
              <div className="grid-2" style={{ marginBottom: 10 }}>
                <label>
                  Project Name
                  <input value={name} onChange={(e) => setName(e.target.value)} required />
                </label>
                <label>
                  Model
                  <select
                    value={selectedModel || modelConfig?.activeModel || ''}
                    onChange={(e) => setSelectedModel(e.target.value)}
                  >
                    {(modelConfig?.providers || [])
                      .filter((p) => p.configured)
                      .flatMap((p) =>
                        (p.models || []).map((m) => (
                          <option key={`${p.id}:${m}`} value={m}>
                            {p.name}: {m}
                          </option>
                        ))
                      )}
                  </select>
                </label>
              </div>
              <label>
                Prompt
                <textarea
                  rows={4}
                  value={requirement}
                  onChange={(e) => setRequirement(e.target.value)}
                  placeholder="Describe the application, API, tests, and constraints..."
                  required
                />
              </label>
              <div className="actions">
                <button type="submit" className="primary-cta" disabled={!!loading}>
                  {loading ? 'Executing Build...' : 'Start Build'}
                </button>
              </div>
            </form>

            <div className="card">
              <h2 className="section-title">AI Orchestration</h2>
              <div className="orchestration-timeline">
                {AGENT_STAGES.map((st, idx) => {
                  const state = getAgentState(idx, st.key);
                  const cls =
                    state === 'Running'
                      ? 'running'
                      : state === 'Completed'
                      ? 'completed'
                      : state === 'Failed'
                      ? 'failed'
                      : state === 'Needs approval'
                      ? 'approval'
                      : '';
                  return (
                    <div key={st.key} className={`agent-step ${cls}`}>
                      <div className="actions" style={{ justifyContent: 'space-between' }}>
                        <strong>{idx + 1}. {st.label}</strong>
                        <span className="badge">{state}</span>
                      </div>
                      <span className="muted-note">{st.desc}</span>
                    </div>
                  );
                })}
              </div>
            </div>

            <div className="card">
              <div className="actions" style={{ justifyContent: 'space-between', marginBottom: 12 }}>
                <h2 className="section-title" style={{ margin: 0 }}>Live Execution Workspace</h2>
                <div className="workspace-tabs" style={{ marginBottom: 0 }}>
                  {[
                    { id: 'progress', label: 'Progress' },
                    { id: 'code', label: 'Code Changes' },
                    { id: 'tests', label: 'Test Results' },
                    { id: 'terminal', label: 'Terminal' },
                    { id: 'insights', label: 'AI Insights' },
                    { id: 'logs', label: 'Logs' },
                  ].map((t) => (
                    <button
                      key={t.id}
                      type="button"
                      className={execTab === t.id ? '' : 'secondary'}
                      onClick={() => {
                        setExecTab(t.id);
                        if (t.id === 'logs') fetchProjectLogs();
                      }}
                    >
                      {t.label}
                    </button>
                  ))}
                </div>
              </div>

              {execTab === 'progress' && (
                <div className="stack">
                  {project?.qualityGate && (
                    <div className="actions" style={{ flexWrap: 'wrap', gap: 8 }}>
                      <span className="badge">Backend Build: {project.qualityGate.backendBuild}</span>
                      <span className="badge">Backend Tests: {project.qualityGate.backendTests}</span>
                      <span className="badge">Frontend Build: {project.qualityGate.frontendBuild}</span>
                      <span className="badge">Preview Health: {project.qualityGate.integrationPreview}</span>
                      <span className="badge">Security: {project.qualityGate.securityScan}</span>
                      <span className="badge">Deploy: {project.qualityGate.deployment}</span>
                    </div>
                  )}
                  {(project?.executionContext?.repairHistory?.length || 0) > 0 && (
                    <div className="stack">
                      <strong>Autonomous Repair History ({project.executionContext.repairHistory.length})</strong>
                      {project.executionContext.repairHistory.map((r, i) => (
                        <div key={i} className="agent-step">
                          <div className="actions" style={{ justifyContent: 'space-between' }}>
                            <span>Attempt #{r.attempt} · {r.agentRole}</span>
                            <span className="badge">{r.passed ? 'PASSED' : 'FAILED'}</span>
                          </div>
                          <span className="muted-note">{r.originalError}</span>
                          {r.filesChanged?.length > 0 && (
                            <span className="muted-note">Modified: {r.filesChanged.join(', ')}</span>
                          )}
                        </div>
                      ))}
                    </div>
                  )}
                  {events.length > 0 && <pre className="terminal-output">{events.join('\n')}</pre>}
                  {solutions.length === 0 && events.length === 0 && !project?.qualityGate && (
                    <p className="muted-note">
                      Submit a prompt above and click Start Build to stream real-time agent progress.
                    </p>
                  )}
                </div>
              )}

              {execTab === 'code' && (
                explorerTarget && (explorerTarget.files?.length > 0 || explorerTarget.analysisJson) ? (
                  <CodeExplorer
                    title={`Files — ${explorerTarget.label || explorerTarget.name}`}
                    files={explorerTarget.files || []}
                    documentationMarkdown={explorerTarget.documentationMarkdown}
                    aiReviewJson={explorerTarget.aiReviewJson}
                    analysisJson={project?.analysisJson}
                    onDownload={explorerDownloadPath ? handleDownloadZip : null}
                  />
                ) : (
                  <p className="muted-note">No generated files yet for the active project.</p>
                )
              )}

              {execTab === 'tests' && (
                <ToolCenterPanel
                  mode="testing"
                  catalog={toolCatalog}
                  project={project}
                  loading={loading}
                  depAnalysis={depAnalysis}
                  dbReport={dbReport}
                  onRunSecurityScan={() => callApi(`/api/projects/${project.id}/security-scan`)}
                  onAnalyzeDeps={handleAnalyzeDeps}
                  onAnalyzeDatabase={handleAnalyzeDatabase}
                  onRunTests={() => callApi(`/api/projects/${project.id}/tests`)}
                />
              )}

              {execTab === 'terminal' && (
                <div className="stack">
                  <div className="actions">
                    {project && (
                      <>
                        <button
                          type="button"
                          onClick={() => callApi(`/api/projects/${project.id}/tests`)}
                          disabled={!!loading || !project.files?.length}
                        >
                          Run Sandbox Tests
                        </button>
                        <button
                          type="button"
                          className="secondary"
                          onClick={() => callApi(`/api/projects/${project.id}/security-scan`)}
                          disabled={!!loading || !project.files?.length}
                        >
                          Run Security Scan
                        </button>
                      </>
                    )}
                  </div>
                  <div className="terminal-output">
                    {[previewStatus?.logs, explorerTarget?.testOutput || project?.testOutput]
                      .filter(Boolean)
                      .join('\n\n') ||
                      'No sandbox terminal output recorded yet. Run a build, Sandbox Tests, or Start Preview.'}
                  </div>
                </div>
              )}

              {execTab === 'insights' && (
                <ContextAndRepairPanel
                  executionContext={project?.executionContext}
                  modelConfig={modelConfig}
                />
              )}

              {execTab === 'logs' && (
                <div className="stack">
                  <div className="actions">
                    <button
                      type="button"
                      className="secondary"
                      onClick={fetchProjectLogs}
                      disabled={!project}
                    >
                      Refresh Logs
                    </button>
                  </div>
                  <div className="terminal-output">
                    {projectLogs.length > 0
                      ? projectLogs
                          .map(
                            (l) =>
                              `[${l.phase || 'LOG'}] ${l.createdAt || ''} · ${l.inputTokens || 0}+${l.outputTokens || 0} tokens · ${l.latencyMs || 0}ms`
                          )
                          .join('\n')
                      : events.length > 0
                      ? events.join('\n')
                      : 'No logs fetched yet.'}
                  </div>
                </div>
              )}
            </div>

            {project && (
              <div className="card">
                <div className="actions" style={{ justifyContent: 'space-between', marginBottom: 10 }}>
                  <div>
                    <h2 className="section-title" style={{ margin: 0 }}>Live Application Preview</h2>
                    <span className="muted-note">
                      Build: <strong>{project.status}</strong> · Preview:{' '}
                      <strong>
                        {previewStatus?.running
                          ? previewStatus.healthy
                            ? `Running (${previewStatus.mode})`
                            : `Starting / Unhealthy (${previewStatus.mode})`
                          : previewStatus?.mode === 'LIBRARY_ONLY'
                          ? 'Library Only (No HTTP server)'
                          : 'Stopped'}
                      </strong>
                    </span>
                  </div>
                  <div className="actions">
                    <button
                      type="button"
                      className="primary-cta"
                      onClick={() => handlePreviewAction('start')}
                      disabled={!!loading || !project.files?.length}
                    >
                      {loading === 'preview-start' ? 'Starting...' : 'Start Preview'}
                    </button>
                    <button
                      type="button"
                      className="secondary"
                      onClick={() => handlePreviewAction('restart')}
                      disabled={!!loading || !project.files?.length}
                    >
                      Restart
                    </button>
                    <button
                      type="button"
                      className="secondary"
                      onClick={() => handlePreviewAction('stop')}
                      disabled={!!loading || !previewStatus?.running}
                    >
                      Stop
                    </button>
                    <button
                      type="button"
                      className="secondary"
                      onClick={() => handlePreviewAction('status')}
                      disabled={!!loading}
                    >
                      Refresh
                    </button>
                    {previewStatus?.running && (
                      <a
                        className="badge"
                        href={`${API_BASE}/api/projects/${project.id}/preview/app/`}
                        target="_blank"
                        rel="noopener noreferrer"
                      >
                        Open in New Tab ↗
                      </a>
                    )}
                    {explorerDownloadPath && (
                      <button type="button" className="secondary" onClick={handleDownloadZip}>
                        Export ZIP
                      </button>
                    )}
                  </div>
                </div>

                {previewStatus?.error && <div className="error">{previewStatus.error}</div>}

                {previewStatus?.running && (
                  <iframe
                    key={previewNonce}
                    title={`Live Preview — ${project.name}`}
                    src={`${API_BASE}/api/projects/${project.id}/preview/app/?v=${previewNonce}`}
                    style={{
                      width: '100%',
                      height: '420px',
                      border: '1px solid var(--border)',
                      borderRadius: '8px',
                      background: '#ffffff',
                    }}
                  />
                )}
              </div>
            )}

            {project?.status === 'FAILED_BUDGET' && (
              <div className="error" style={{ marginBottom: 12 }}>
                <strong>Daily token budget exhausted.</strong> New builds and plain retries are paused until 00:00 IST.
                {user?.dailyTokenLimit ? ` (${user.dailyTokensUsed || 0} / ${user.dailyTokenLimit} tokens used today)` : ''}
              </div>
            )}

            {solutions.length > 0 && project?.status !== 'FAILED_BUDGET' && (
              <div className="card">
                <h2 className="section-title">Solution Comparison</h2>
                <div className="grid-3">
                  {solutions.map((sol) => (
                    <div
                      key={sol.solutionId}
                      className={`sol-card ${project.selectedSolutionId === sol.solutionId ? 'selected' : ''}`}
                    >
                      <div className="actions" style={{ justifyContent: 'space-between' }}>
                        <strong>{sol.label}</strong>
                        <span
                          className={`badge ${
                            sol.status === 'COMPLETED' && sol.testsPassed
                              ? 'ok'
                              : sol.status === 'FAILED' || sol.status === 'BLOCKED_BUDGET'
                              ? 'fail'
                              : ''
                          }`}
                        >
                          {sol.status}
                        </span>
                      </div>
                      {project.recommendedSolutionId === sol.solutionId && (
                        <div style={{ color: '#22c55e', fontWeight: 600, fontSize: '0.84rem', marginTop: 6 }}>
                          Recommended (Tests + Security Passed)
                        </div>
                      )}
                      {sol.errorMessage && (
                        <p style={{ color: 'var(--danger)', fontSize: '0.82rem' }}>{sol.errorMessage}</p>
                      )}
                      <p style={{ fontSize: '0.82rem', color: 'var(--muted)' }}>
                        Tests: {sol.testExecutionStatus || (sol.testsPassed ? 'PASSED' : 'NOT_RUN')} | Security:{' '}
                        {sol.securityScanStatus || (sol.securityScanPassed ? 'PASSED' : 'NOT_SCANNED')} | Coverage:{' '}
                        {sol.coveragePercent != null ? `${sol.coveragePercent.toFixed(1)}%` : 'Unavailable'} |
                        Retries: {sol.debugAttempts}
                      </p>
                      <div className="actions">
                        <button
                          type="button"
                          onClick={() =>
                            callApi(`/api/projects/${project.id}/solutions/${sol.solutionId}/select`)
                          }
                          disabled={!!loading || sol.status !== 'COMPLETED'}
                          title={sol.status !== 'COMPLETED' ? 'Solution must complete before selecting' : 'Select this solution'}
                        >
                          {project.selectedSolutionId === sol.solutionId ? 'Selected' : 'Select'}
                        </button>
                        <button
                          type="button"
                          className="secondary"
                          onClick={() => setInspectedId(sol.solutionId)}
                          disabled={!sol.files?.length}
                          title={!sol.files?.length ? 'No generated files available yet' : 'Inspect generated code'}
                        >
                          Inspect Code
                        </button>
                        {(sol.status === 'FAILED' || sol.status === 'BLOCKED_BUDGET') && (
                          <button
                            type="button"
                            onClick={() => retryFailedSolution(sol.solutionId)}
                            disabled={!!loading || project.status === 'FAILED_BUDGET' || (user?.dailyTokenLimit > 0 && (user?.dailyTokensUsed || 0) >= user.dailyTokenLimit)}
                            title={
                              project.status === 'FAILED_BUDGET' || (user?.dailyTokenLimit > 0 && (user?.dailyTokensUsed || 0) >= user.dailyTokenLimit)
                                ? 'Disabled: daily token budget is exhausted until 00:00 IST'
                                : 'Retry failed solution'
                            }
                          >
                            Retry
                          </button>
                        )}
                      </div>
                    </div>
                  ))}
                </div>

                <table className="compare">
                  <thead>
                    <tr>
                      <th>Solution</th>
                      <th>Measured Tests</th>
                      <th>Measured Coverage</th>
                      <th>Security Scan</th>
                      <th>AI Assessment (Q/A/M)</th>
                      <th>Latency</th>
                      <th>Tokens</th>
                      <th>Retries</th>
                    </tr>
                  </thead>
                  <tbody>
                    {solutions.map((sol) => (
                      <tr key={sol.solutionId}>
                        <td>{sol.label}</td>
                        <td>{sol.status === 'COMPLETED' ? (sol.testsPassed ? 'Passed' : 'Failed') : sol.status}</td>
                        <td>{sol.coveragePercent != null ? `${sol.coveragePercent.toFixed(1)}%` : 'Unavailable'}</td>
                        <td>{sol.securityScanPassed ? 'Clean' : `${sol.securityFindings?.length || 0} findings`}</td>
                        <td>
                          {sol.codeQualityScore ?? 'N/A'} / {sol.architectureScore ?? 'N/A'} /{' '}
                          {sol.maintainabilityScore ?? 'N/A'}
                        </td>
                        <td>{sol.latencyMs ? `${sol.latencyMs} ms` : 'N/A'}</td>
                        <td>{sol.inputTokens + sol.outputTokens}</td>
                        <td>{sol.debugAttempts}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}

            {explorerTarget && (explorerTarget.files?.length > 0 || explorerTarget.analysisJson) && (
              <CodeExplorer
                title={`Generated Files — ${explorerTarget.label || explorerTarget.name}`}
                files={explorerTarget.files || []}
                documentationMarkdown={explorerTarget.documentationMarkdown}
                aiReviewJson={explorerTarget.aiReviewJson}
                analysisJson={project?.analysisJson}
                onDownload={explorerDownloadPath ? handleDownloadZip : null}
              />
            )}

            {project && (
              <div className="card">
                <h2 className="section-title">Release Approval</h2>
                <p style={{ fontSize: '0.9rem' }}>
                  <strong>Selected:</strong> <code>{project.selectedSolutionId || 'single-pipeline'}</code> |{' '}
                  <strong>Tests:</strong> {project.testsPassed ? 'Passed' : 'Not Passed'} |{' '}
                  <strong>Security:</strong> {project.securityScanPassed ? 'Passed' : 'Not Passed'}
                </p>
                <div className="checkbox-row">
                  <input
                    id="review-approve"
                    type="checkbox"
                    checked={approved}
                    onChange={(e) => setApproved(e.target.checked)}
                  />
                  <label htmlFor="review-approve">
                    Developer Review Checkpoint: I have reviewed the selected solution, tests, and security scan.
                  </label>
                  <button
                    className="success"
                    onClick={() => callApi(`/api/projects/${project.id}/deploy`, 'POST', { approved })}
                    disabled={!!loading || !approved || !project.testsPassed || !project.securityScanPassed}
                  >
                    Approve &amp; Deploy
                  </button>
                </div>

                {project.deploymentSummary && (
                  <p style={{ color: '#22c55e', marginTop: 10 }}>{project.deploymentSummary}</p>
                )}

                <details className="advanced">
                  <summary>Advanced Controls (Single-Stage Manual Actions)</summary>
                  <div className="actions" style={{ marginTop: 10 }}>
                    <button className="success" onClick={runAsyncPipeline} disabled={!!loading}>
                      Run Single Pipeline (Async + SSE)
                    </button>
                    <button onClick={() => callApi(`/api/projects/${project.id}/analyze`)} disabled={!!loading}>
                      Analyze
                    </button>
                    <button
                      onClick={() => callApi(`/api/projects/${project.id}/generate`)}
                      disabled={!!loading || !project.analysisJson}
                    >
                      Generate
                    </button>
                    <button
                      onClick={() => callApi(`/api/projects/${project.id}/tests`)}
                      disabled={!!loading || !project.files?.length}
                    >
                      Run Tests
                    </button>
                    <button
                      onClick={() => callApi(`/api/projects/${project.id}/debug`)}
                      disabled={!!loading || !project.files?.length}
                    >
                      Debug
                    </button>
                    <button
                      onClick={() => callApi(`/api/projects/${project.id}/docs`)}
                      disabled={!!loading || !project.files?.length}
                    >
                      Docs
                    </button>
                    <button
                      onClick={() => callApi(`/api/projects/${project.id}/review`)}
                      disabled={!!loading || !project.files?.length}
                    >
                      AI Reviewer
                    </button>
                    <button
                      onClick={() => callApi(`/api/projects/${project.id}/security-scan`)}
                      disabled={!!loading || !project.files?.length}
                    >
                      Security Scan
                    </button>
                  </div>
                </details>
              </div>
            )}
          </div>
        )}
      </main>
    </div>
  );
}
