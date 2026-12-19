import { useEffect, useState } from 'react';

const KEYWORD_SPLIT =
  /\b(public|private|protected|class|interface|record|enum|return|if|else|for|while|new|throw|throws|import|package|void|boolean|int|long|double|final|static|try|catch)\b/g;
const KEYWORD_EXACT =
  /^(public|private|protected|class|interface|record|enum|return|if|else|for|while|new|throw|throws|import|package|void|boolean|int|long|double|final|static|try|catch)$/;

function highlightLine(line) {
  const parts = line.split(/(".*?")/g);
  return parts.map((part, idx) => {
    if (part.startsWith('"') && part.endsWith('"')) {
      return (
        <span key={idx} style={{ color: '#4ade80' }}>
          {part}
        </span>
      );
    }
    const tokens = part.split(KEYWORD_SPLIT);
    return tokens.map((tok, j) =>
      KEYWORD_EXACT.test(tok) ? (
        <span key={`${idx}-${j}`} style={{ color: '#38bdf8', fontWeight: 600 }}>
          {tok}
        </span>
      ) : (
        <span key={`${idx}-${j}`}>{tok}</span>
      )
    );
  });
}

export default function CodeExplorer({
  title,
  files = [],
  documentationMarkdown,
  aiReviewJson,
  analysisJson,
  onDownload,
}) {
  const [tab, setTab] = useState('code');
  const [selectedPath, setSelectedPath] = useState(files[0]?.path || '');

  useEffect(() => {
    if (files.length && !files.some((f) => f.path === selectedPath)) {
      setSelectedPath(files[0].path);
    }
  }, [files, selectedPath]);

  const activeFile = files.find((f) => f.path === selectedPath) || files[0];
  const sortedFiles = [...files].sort((a, b) => a.path.localeCompare(b.path));

  return (
    <div className="card">
      <div className="actions" style={{ justifyContent: 'space-between', marginBottom: 12 }}>
        <h3 style={{ margin: 0 }}>{title}</h3>
        <div className="actions">
          <button
            type="button"
            className={tab === 'code' ? '' : 'secondary'}
            onClick={() => setTab('code')}
          >
            Code ({files.length})
          </button>
          <button
            type="button"
            className={tab === 'docs' ? '' : 'secondary'}
            onClick={() => setTab('docs')}
            disabled={!documentationMarkdown}
          >
            Docs
          </button>
          <button
            type="button"
            className={tab === 'arch' ? '' : 'secondary'}
            onClick={() => setTab('arch')}
            disabled={!analysisJson}
          >
            Architecture
          </button>
          <button
            type="button"
            className={tab === 'review' ? '' : 'secondary'}
            onClick={() => setTab('review')}
            disabled={!aiReviewJson}
          >
            AI Review
          </button>
          {onDownload && files.length > 0 && (
            <button type="button" className="secondary" onClick={onDownload}>
              Download ZIP
            </button>
          )}
        </div>
      </div>

      {tab === 'code' && (
        files.length === 0 ? (
          <p style={{ color: 'var(--muted)' }}>No generated files yet.</p>
        ) : (
          <div className="explorer">
            <div className="file-tree">
              {sortedFiles.map((f) => (
                <button
                  key={f.path}
                  type="button"
                  className={`file-btn ${activeFile?.path === f.path ? 'active' : ''}`}
                  onClick={() => setSelectedPath(f.path)}
                >
                  {f.path}
                </button>
              ))}
            </div>
            <pre>
              {(activeFile?.content || '').split('\n').map((line, i) => (
                <div key={i}>
                  <span style={{ color: 'var(--muted)', userSelect: 'none', marginRight: 12 }}>
                    {String(i + 1).padStart(3, ' ')}
                  </span>
                  {highlightLine(line)}
                </div>
              ))}
            </pre>
          </div>
        )
      )}

      {tab === 'docs' && <pre>{documentationMarkdown || 'No documentation generated.'}</pre>}
      {tab === 'arch' && <pre>{analysisJson || 'No architecture analysis available.'}</pre>}
      {tab === 'review' && <pre>{aiReviewJson || 'No AI review available.'}</pre>}
    </div>
  );
}
