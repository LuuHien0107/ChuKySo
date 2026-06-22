import { useCallback, useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import {
  adminListSigningLogs,
  adminListUserDocuments,
  adminListUsers,
  adminLockUser,
  adminUnlockUser,
} from '../api';

export default function AdminPage() {
  const navigate = useNavigate();
  const username = localStorage.getItem('username') || 'Admin';
  const [users, setUsers] = useState([]);
  const [signingLogs, setSigningLogs] = useState([]);
  const [selectedUserId, setSelectedUserId] = useState(null);
  const [userDocuments, setUserDocuments] = useState([]);
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  const [loading, setLoading] = useState(true);
  const [actionLoading, setActionLoading] = useState(null);

  const loadUsers = useCallback(async () => {
    const { data } = await adminListUsers();
    setUsers(data);
  }, []);

  const loadSigningLogs = useCallback(async () => {
    const { data } = await adminListSigningLogs();
    setSigningLogs(data);
  }, []);

  const loadAll = useCallback(async () => {
    setLoading(true);
    setError('');
    try {
      await Promise.all([loadUsers(), loadSigningLogs()]);
    } catch (err) {
      setError(err.response?.data?.error || 'Không tải được dữ liệu quản trị');
    } finally {
      setLoading(false);
    }
  }, [loadUsers, loadSigningLogs]);

  useEffect(() => {
    loadAll();
  }, [loadAll]);

  const handleLogout = () => {
    localStorage.clear();
    navigate('/login');
  };

  const handleLockToggle = async (user) => {
    setActionLoading(user.id);
    setError('');
    setMessage('');
    try {
      const action = user.locked ? adminUnlockUser : adminLockUser;
      const { data } = await action(user.id);
      setMessage(
        data.locked
          ? `Đã khóa tài khoản ${data.username}`
          : `Đã mở khóa tài khoản ${data.username}`
      );
      await loadUsers();
      if (selectedUserId === user.id && data.locked) {
        setSelectedUserId(null);
        setUserDocuments([]);
      }
    } catch (err) {
      setError(err.response?.data?.error || 'Thao tác thất bại');
    } finally {
      setActionLoading(null);
    }
  };

  const handleViewDocuments = async (userId) => {
    setSelectedUserId(userId);
    setError('');
    try {
      const { data } = await adminListUserDocuments(userId);
      setUserDocuments(data);
    } catch (err) {
      setError(err.response?.data?.error || 'Không tải được tài liệu của user');
      setUserDocuments([]);
    }
  };

  const selectedUser = users.find((u) => u.id === selectedUserId);

  return (
    <div className="container admin-container">
      <div className="nav">
        <h1 style={{ margin: 0 }}>Quản trị hệ thống</h1>
        <Link to="/" className="nav-link">
          Dashboard
        </Link>
        <span>Xin chào, {username}</span>
        <button className="secondary" onClick={handleLogout}>
          Đăng xuất
        </button>
      </div>

      {error && <div className="error">{error}</div>}
      {message && <div className="success">{message}</div>}

      {loading ? (
        <div className="card">
          <p>Đang tải dữ liệu...</p>
        </div>
      ) : (
        <>
          <div className="card">
            <h2>Quản lý người dùng</h2>
            <table>
              <thead>
                <tr>
                  <th>Tên đăng nhập</th>
                  <th>Email</th>
                  <th>Vai trò</th>
                  <th>Trạng thái</th>
                  <th>Số tài liệu</th>
                  <th>Ngày tạo</th>
                  <th>Thao tác</th>
                </tr>
              </thead>
              <tbody>
                {users.length === 0 ? (
                  <tr>
                    <td colSpan={7} style={{ color: '#94a3b8' }}>
                      Chưa có người dùng
                    </td>
                  </tr>
                ) : (
                  users.map((user) => (
                    <tr key={user.id}>
                      <td>{user.username}</td>
                      <td>{user.email}</td>
                      <td>
                        <span className={`role-badge ${user.role}`}>{user.role}</span>
                      </td>
                      <td>
                        {user.locked ? (
                          <span className="status FAILED">LOCKED</span>
                        ) : (
                          <span className="status COMPLETED">ACTIVE</span>
                        )}
                      </td>
                      <td>{user.documentCount}</td>
                      <td>
                        {user.createdAt
                          ? new Date(user.createdAt).toLocaleString('vi-VN')
                          : '-'}
                      </td>
                      <td className="action-cell">
                        <button
                          className="secondary"
                          onClick={() => handleViewDocuments(user.id)}
                        >
                          Xem tài liệu
                        </button>
                        {user.role !== 'ADMIN' && (
                          <button
                            onClick={() => handleLockToggle(user)}
                            disabled={actionLoading === user.id}
                          >
                            {actionLoading === user.id
                              ? 'Đang xử lý...'
                              : user.locked
                                ? 'Mở khóa'
                                : 'Khóa'}
                          </button>
                        )}
                      </td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>

          {selectedUser && (
            <div className="card">
              <h2>
                Tài liệu của {selectedUser.username}
              </h2>
              <table>
                <thead>
                  <tr>
                    <th>Tên file</th>
                    <th>Trạng thái</th>
                    <th>Upload</th>
                    <th>Ký xong</th>
                  </tr>
                </thead>
                <tbody>
                  {userDocuments.length === 0 ? (
                    <tr>
                      <td colSpan={4} style={{ color: '#94a3b8' }}>
                        User chưa upload tài liệu nào
                      </td>
                    </tr>
                  ) : (
                    userDocuments.map((doc) => (
                      <tr key={doc.id}>
                        <td>{doc.originalFileName}</td>
                        <td>
                          <span className={`status ${doc.status}`}>{doc.status}</span>
                        </td>
                        <td>
                          {doc.uploadedAt
                            ? new Date(doc.uploadedAt).toLocaleString('vi-VN')
                            : '-'}
                        </td>
                        <td>
                          {doc.signedAt
                            ? new Date(doc.signedAt).toLocaleString('vi-VN')
                            : '-'}
                        </td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>
          )}

          <div className="card">
            <h2>Log ký số</h2>
            <table>
              <thead>
                <tr>
                  <th>Trace ID</th>
                  <th>User</th>
                  <th>Trạng thái</th>
                  <th>Số tài liệu</th>
                  <th>Thời gian yêu cầu</th>
                  <th>Hoàn tất</th>
                  <th>Lỗi</th>
                </tr>
              </thead>
              <tbody>
                {signingLogs.length === 0 ? (
                  <tr>
                    <td colSpan={7} style={{ color: '#94a3b8' }}>
                      Chưa có log ký số
                    </td>
                  </tr>
                ) : (
                  signingLogs.map((log) => (
                    <tr key={log.id}>
                      <td>
                        <code>{log.traceId}</code>
                      </td>
                      <td>{log.username}</td>
                      <td>
                        <span className={`status ${log.status}`}>{log.status}</span>
                      </td>
                      <td>{log.documentIds?.length ?? 0}</td>
                      <td>
                        {log.requestedAt
                          ? new Date(log.requestedAt).toLocaleString('vi-VN')
                          : '-'}
                      </td>
                      <td>
                        {log.completedAt
                          ? new Date(log.completedAt).toLocaleString('vi-VN')
                          : '-'}
                      </td>
                      <td>{log.errorMessage || '-'}</td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        </>
      )}
    </div>
  );
}
