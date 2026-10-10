import { useCallback, useEffect, useState } from 'react';
import { listUsers, setUserRoles } from '../api/auth';
import type { AdminUser, Page } from '../api/types';
import { Pagination } from '../components/Pagination';

/** ADMIN only: who may organize events. (Roles take effect the next time that person's session is renewed.) */
export function AdminUsersPage() {
  const [page, setPage] = useState(0);
  const [data, setData] = useState<Page<AdminUser> | null>(null);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(() => {
    listUsers(page).then(setData).catch((e: Error) => setError(e.message));
  }, [page]);
  useEffect(load, [load]);

  async function toggleOrganizer(u: AdminUser) {
    setError(null);
    const roles = new Set(u.roles);
    if (roles.has('ORGANIZER')) roles.delete('ORGANIZER');
    else roles.add('ORGANIZER');
    try {
      await setUserRoles(u.id, [...roles]);
      load();
    } catch (e) {
      setError((e as Error).message);
    }
  }

  if (!data) return <div className="page-status">{error ?? 'Loading...'}</div>;

  return (
    <section>
      <h1>Users</h1>
      {error && <p className="error">{error}</p>}
      <table className="table">
        <thead>
          <tr><th>Name</th><th>Email</th><th>Roles</th><th>Verified</th><th /></tr>
        </thead>
        <tbody>
          {data.content.map((u) => (
            <tr key={u.id}>
              <td>{u.fullName}</td>
              <td>{u.email}</td>
              <td>{u.roles.join(', ')}</td>
              <td>{u.emailVerified ? 'yes' : 'no'}</td>
              <td>
                {!u.roles.includes('ADMIN') && (
                  <button type="button" className="button-outline" onClick={() => toggleOrganizer(u)}>
                    {u.roles.includes('ORGANIZER') ? 'Remove organizer' : 'Make organizer'}
                  </button>
                )}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
      <Pagination page={data.number} totalPages={data.totalPages} onPageChange={setPage} />
    </section>
  );
}
