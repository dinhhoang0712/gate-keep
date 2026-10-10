import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { listDevices, registerDevice, revokeDevice } from '../../api/devices';
import type { Device, RegisteredDevice } from '../../api/types';
import { formatDateTime } from '../../utils/format';

export function DevicesTab({ eventId }: { eventId: string }) {
  const [devices, setDevices] = useState<Device[]>([]);
  const [label, setLabel] = useState('');
  const [fresh, setFresh] = useState<RegisteredDevice | null>(null);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(() => {
    listDevices(eventId).then(setDevices).catch((e: Error) => setError(e.message));
  }, [eventId]);
  useEffect(load, [load]);

  async function add(e: FormEvent) {
    e.preventDefault();
    setError(null);
    try {
      setFresh(await registerDevice(label, eventId));
      setLabel('');
      load();
    } catch (err) {
      setError((err as Error).message);
    }
  }

  async function revoke(id: string) {
    if (!window.confirm('Revoke this device? Its key stops working immediately and cannot be restored.')) return;
    try {
      await revokeDevice(id);
      load();
    } catch (err) {
      setError((err as Error).message);
    }
  }

  return (
    <div>
      {fresh && (
        <div className="card key-card">
          <p>
            <strong>{fresh.label}</strong> registered. Copy its key now - it is shown once and cannot be retrieved later:
          </p>
          <code className="device-key">{fresh.apiKey}</code>
          <p className="row-actions">
            <button type="button" className="button-outline" onClick={() => navigator.clipboard?.writeText(fresh.apiKey)}>Copy</button>
            <button type="button" className="button-outline" onClick={() => setFresh(null)}>I have saved it</button>
          </p>
        </div>
      )}

      <form onSubmit={add} className="form inline-form">
        <label>New device label (e.g. "Gate A") <input value={label} onChange={(e) => setLabel(e.target.value)} required /></label>
        <button type="submit">Register device</button>
      </form>
      {error && <p className="error">{error}</p>}

      <table className="table">
        <thead>
          <tr><th>Label</th><th>Status</th><th>Registered</th><th>Last seen</th><th /></tr>
        </thead>
        <tbody>
          {devices.map((d) => (
            <tr key={d.deviceId} className={d.status === 'REVOKED' ? 'muted' : ''}>
              <td>{d.label}</td>
              <td><span className={`badge ${d.status === 'ACTIVE' ? 'badge-ok' : ''}`}>{d.status}</span></td>
              <td>{formatDateTime(d.createdAt)}</td>
              <td>{d.lastSeenAt ? formatDateTime(d.lastSeenAt) : 'never'}</td>
              <td>{d.status === 'ACTIVE' && <button type="button" className="button-outline" onClick={() => revoke(d.deviceId)}>Revoke</button>}</td>
            </tr>
          ))}
        </tbody>
      </table>
      {devices.length === 0 && <p>No devices yet. Register one for each gate, then open the Check-in page on that device and enter its key.</p>}
    </div>
  );
}
