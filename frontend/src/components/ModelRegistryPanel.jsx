export default function ModelRegistryPanel({
  modelConfig,
  selectedProvider,
  setSelectedProvider,
  selectedModel,
  setSelectedModel,
}) {
  if (!modelConfig) {
    return (
      <div className="card">
        <p style={{ color: 'var(--muted)', margin: 0 }}>Loading configured model registry...</p>
      </div>
    );
  }

  const providers = modelConfig.providers || [];

  return (
    <div className="card stack">
      <div className="actions" style={{ justifyContent: 'space-between' }}>
        <div>
          <h2 style={{ margin: 0 }}>AI Model Provider Registry</h2>
          <span style={{ fontSize: '0.84rem', color: 'var(--muted)' }}>
            Active server default: <code>{modelConfig.provider}:{modelConfig.activeModel}</code>{' '}
            ({modelConfig.demoMode ? 'DEMO_MODE' : 'LIVE API'}) · Precedence: Project Override &gt; Role Policy &gt; Server Default
          </span>
        </div>
        <button
          type="button"
          className="secondary"
          onClick={() => {
            setSelectedProvider('');
            setSelectedModel('');
          }}
        >
          Use Auto Selection
        </button>
      </div>

      <table className="data-table">
        <thead>
          <tr>
            <th>Provider</th>
            <th>Available Models</th>
            <th>Status</th>
            <th>Notes</th>
            <th>Select</th>
          </tr>
        </thead>
        <tbody>
          {providers.map((p) => (
            <tr key={p.id}>
              <td><strong>{p.name}</strong></td>
              <td>{(p.models || []).map((m) => <code key={m} style={{ marginRight: 6 }}>{m}</code>)}</td>
              <td>
                <span className={`badge ${p.configured ? 'ok' : ''}`}>
                  {p.active ? 'ACTIVE' : p.configured ? 'CONFIGURED' : 'NOT CONFIGURED'}
                </span>
              </td>
              <td style={{ fontSize: '0.82rem', color: 'var(--muted)' }}>{p.notes}</td>
              <td>
                <button
                  type="button"
                  className={selectedProvider === p.id ? '' : 'secondary'}
                  disabled={!p.configured || (p.notes && p.notes.includes('requires activation'))}
                  title={
                    !p.configured
                      ? 'Configure API key on server to enable this provider'
                      : p.notes && p.notes.includes('requires activation')
                      ? 'Provider adapter is not yet activated'
                      : 'Select provider for new projects'
                  }
                  onClick={() => {
                    setSelectedProvider(p.id);
                    setSelectedModel(p.models?.[0] || '');
                  }}
                >
                  {selectedProvider === p.id ? 'Selected' : 'Select'}
                </button>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
