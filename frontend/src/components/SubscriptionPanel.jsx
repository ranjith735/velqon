import { useState } from 'react';

export default function SubscriptionPanel({ quotaStatus, onCheckout, checkoutMessage }) {
  const [billingCycle, setBillingCycle] = useState('MONTHLY');

  if (!quotaStatus) {
    return (
      <div className="card">
        <p style={{ color: 'var(--muted)', margin: 0 }}>Loading subscription and quota status...</p>
      </div>
    );
  }

  const exhausted = quotaStatus.remaining <= 0;

  return (
    <div className="stack">
      {exhausted && (
        <div className="card quota-banner">
          <h2 style={{ marginTop: 0, color: 'var(--warn)' }}>Daily free usage completed.</h2>
          <p style={{ margin: '6px 0 0' }}>
            You have used {quotaStatus.dailyUsed} / {quotaStatus.dailyLimit} daily AI task executions
            on your <strong>{quotaStatus.planTier}</strong> plan. {quotaStatus.resetDisplay}.
          </p>
        </div>
      )}

      <div className="card">
        <div className="actions" style={{ justifyContent: 'space-between' }}>
          <div>
            <h2 style={{ margin: 0 }}>Usage &amp; Subscription</h2>
            <span style={{ fontSize: '0.86rem', color: 'var(--muted)' }}>
              {quotaStatus.planTier} plan · {quotaStatus.dailyUsed} / {quotaStatus.dailyLimit} daily
              executions used · {quotaStatus.remaining} remaining · {quotaStatus.resetDisplay}
            </span>
          </div>
          <div className="actions">
            <button
              type="button"
              className={billingCycle === 'MONTHLY' ? '' : 'secondary'}
              onClick={() => setBillingCycle('MONTHLY')}
            >
              Monthly
            </button>
            <button
              type="button"
              className={billingCycle === 'ANNUAL' ? '' : 'secondary'}
              onClick={() => setBillingCycle('ANNUAL')}
            >
              Annual
            </button>
          </div>
        </div>

        {checkoutMessage && (
          <div className="info-pill" style={{ marginTop: 12 }}>
            {checkoutMessage}
          </div>
        )}

        <div className="plan-grid" style={{ marginTop: 16 }}>
          {(quotaStatus.plans || []).map((plan) => {
            const isCurrent = quotaStatus.planTier === plan.id;
            const price = billingCycle === 'ANNUAL' ? plan.annualPriceInr : plan.monthlyPriceInr;
            return (
              <div key={plan.id} className={`plan-card ${isCurrent ? 'active' : ''}`}>
                <div className="actions" style={{ justifyContent: 'space-between' }}>
                  <strong>{plan.name}</strong>
                  {isCurrent && <span className="badge ok">CURRENT</span>}
                </div>
                <div className="plan-price">
                  {price === 0 ? '₹0' : `₹${price}`}
                  <span style={{ fontSize: '0.8rem', color: 'var(--muted)', fontWeight: 400 }}>
                    {price === 0 ? '' : billingCycle === 'ANNUAL' ? ' / year' : ' / month'}
                  </span>
                </div>
                <ul className="task-list">
                  {(plan.features || []).map((f, i) => (
                    <li key={i}>{f}</li>
                  ))}
                </ul>
                {!isCurrent && plan.id !== 'FREE' && (
                  <button
                    type="button"
                    onClick={() => onCheckout(plan.id, billingCycle)}
                    style={{ marginTop: 'auto' }}
                  >
                    Upgrade to {plan.name}
                  </button>
                )}
              </div>
            );
          })}
        </div>
      </div>

      <div className="card">
        <h3 style={{ marginTop: 0 }}>Recent Usage Ledger</h3>
        {(quotaStatus.usageHistory || []).length === 0 ? (
          <p style={{ color: 'var(--muted)', margin: 0 }}>No task executions recorded yet.</p>
        ) : (
          <table className="data-table">
            <thead>
              <tr>
                <th>Time</th>
                <th>Action</th>
                <th>Project</th>
                <th>Plan</th>
                <th>Credits</th>
              </tr>
            </thead>
            <tbody>
              {quotaStatus.usageHistory.map((entry, idx) => (
                <tr key={idx}>
                  <td>{new Date(entry.timestamp).toLocaleString()}</td>
                  <td>{entry.action}</td>
                  <td><code>{entry.projectId}</code></td>
                  <td>{entry.planTier}</td>
                  <td>{entry.credits}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>
    </div>
  );
}
