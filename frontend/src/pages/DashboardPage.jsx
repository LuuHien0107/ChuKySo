import { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import {
  downloadSigned,
  getSigningStatus,
  listDocuments,
  signDocuments,
  uploadDocument,
} from '../api';

export default function DashboardPage() {
  const navigate = useNavigate();
  const username = localStorage.getItem('username') || 'User';
  const role = localStorage.getItem('role');
  const [documents, setDocuments] = useState([]);
  const [selected, setSelected] = useState([]);
  const [pin, setPin] = useState('');
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  const [uploading, setUploading] = useState(false);
  const [signing, setSigning] = useState(false);
  const [traceId, setTraceId] = useState(null);
  const [jobStatus, setJobStatus] = useState(null);
  const pollRef = useRef(null);

  const loadDocuments = useCallback(async () => {
    try {
      const { data } = await listDocuments();
      setDocuments(data);
    } catch (err) {
      setError(err.response?.data?.error || 'Không tải được danh sách tài liệu');
    }
  }, []);

  useEffect(() => {
    loadDocuments();
    return () => {
      if (pollRef.current) clearInterval(pollRef.current);
    };
  }, [loadDocuments]);

  const handleLogout = () => {
    localStorage.clear();
    navigate('/login');
  };

  const handleUpload = async (e) => {
    const file = e.target.files?.[0];
    if (!file) return;
    setUploading(true);
    setError('');
    try {
      await uploadDocument(file);
      setMessage(`Đã upload: ${file.name}`);
      await loadDocuments();
    } catch (err) {
      setError(err.response?.data?.error || 'Upload thất bại');
    } finally {
      setUploading(false);
      e.target.value = '';
    }
  };

  const toggleSelect = (id) => {
    setSelected((prev) =>
      prev.includes(id) ? prev.filter((x) => x !== id) : [...prev, id]
    );
  };

  const startPolling = (tid) => {
    if (pollRef.current) clearInterval(pollRef.current);
    pollRef.current = setInterval(async () => {
      try {
        const { data } = await getSigningStatus(tid);
        setJobStatus(data);
        if (data.status === 'COMPLETED' || data.status === 'FAILED') {
          clearInterval(pollRef.current);
          pollRef.current = null;
          setSigning(false);
          await loadDocuments();
        }
      } catch {
        clearInterval(pollRef.current);
        pollRef.current = null;
        setSigning(false);
      }
    }, 2000);
  };

  const handleSign = async () => {
    if (selected.length === 0) {
      setError('Chọn ít nhất một tài liệu');
      return;
    }
    if (!/^\d{6}$/.test(pin)) {
      setError('PIN phải gồm 6 chữ số');
      return;
    }
    setSigning(true);
    setError('');
    setMessage('');
    setJobStatus(null);
    try {
      const { data } = await signDocuments(selected, pin);
      setTraceId(data.traceId);
      setJobStatus({ traceId: data.traceId, status: data.status });
      startPolling(data.traceId);
      setSelected([]);
      setPin('');
    } catch (err) {
      setError(err.response?.data?.error || 'Gửi yêu cầu ký thất bại');
      setSigning(false);
    }
  };

  const handleDownload = async (id, fileName) => {
    try {
      const { data } = await downloadSigned(id);
      const url = window.URL.createObjectURL(new Blob([data], { type: 'application/pdf' }));
      const a = document.createElement('a');
      a.href = url;
      a.download = fileName.replace('.pdf', '_signed.pdf');
      a.click();
      window.URL.revokeObjectURL(url);
    } catch (err) {
      setError(err.response?.data?.error || 'Tải file thất bại');
    }
  };

  const signableDocs = documents.filter((d) => d.status === 'UPLOADED');

  return (
    <div className="container">
      <div className="nav">
        <h1 style={{ margin: 0 }}>Chữ ký số</h1>
        {role === 'ADMIN' && (
          <Link to="/admin" className="nav-link">
            Quản trị
          </Link>
        )}
        <span>Xin chào, {username}</span>
        <button className="secondary" onClick={handleLogout}>
          Đăng xuất
        </button>
      </div>

      {error && <div className="error">{error}</div>}
      {message && <div className="success">{message}</div>}

      <div className="card">
        <h2>Upload PDF</h2>
        <input
          type="file"
          accept=".pdf,application/pdf"
          onChange={handleUpload}
          disabled={uploading}
        />
        {uploading && <p>Đang upload...</p>}
      </div>

      <div className="card">
        <h2>Ký số bất đồng bộ</h2>
        {signableDocs.length === 0 ? (
          <p style={{ color: '#94a3b8' }}>Chưa có tài liệu nào sẵn sàng để ký.</p>
        ) : (
          <div className="checkbox-list">
            {signableDocs.map((doc) => (
              <label key={doc.id} className="checkbox-item">
                <input
                  type="checkbox"
                  checked={selected.includes(doc.id)}
                  onChange={() => toggleSelect(doc.id)}
                  disabled={signing}
                />
                {doc.originalFileName}
              </label>
            ))}
          </div>
        )}
        <input
          type="text"
          placeholder="PIN 6 chữ số"
          value={pin}
          onChange={(e) => setPin(e.target.value.replace(/\D/g, '').slice(0, 6))}
          maxLength={6}
          disabled={signing}
        />
        <button onClick={handleSign} disabled={signing || selected.length === 0}>
          {signing ? 'Đang xử lý...' : 'Ký số'}
        </button>
      </div>

      {traceId && jobStatus && (
        <div className="card">
          <h2>Trạng thái ký số</h2>
          <p>
            TraceID: <code>{traceId}</code>
          </p>
          <p>
            Trạng thái:{' '}
            <span className={`status ${jobStatus.status}`}>{jobStatus.status}</span>
          </p>
          {jobStatus.errorMessage && (
            <p className="error">{jobStatus.errorMessage}</p>
          )}
          {jobStatus.status === 'COMPLETED' && (
            <p className="success">Ký số hoàn tất!</p>
          )}
        </div>
      )}

      <div className="card">
        <h2>Danh sách tài liệu</h2>
        <table>
          <thead>
            <tr>
              <th>Tên file</th>
              <th>Trạng thái</th>
              <th>Upload</th>
              <th>Thao tác</th>
            </tr>
          </thead>
          <tbody>
            {documents.length === 0 ? (
              <tr>
                <td colSpan={4} style={{ color: '#94a3b8' }}>
                  Chưa có tài liệu
                </td>
              </tr>
            ) : (
              documents.map((doc) => (
                <tr key={doc.id}>
                  <td>{doc.originalFileName}</td>
                  <td>
                    <span className={`status ${doc.status}`}>{doc.status}</span>
                  </td>
                  <td>{doc.uploadedAt ? new Date(doc.uploadedAt).toLocaleString('vi-VN') : '-'}</td>
                  <td>
                    {doc.status === 'SIGNED' && (
                      <button
                        className="secondary"
                        onClick={() => handleDownload(doc.id, doc.originalFileName)}
                      >
                        Tải PDF đã ký
                      </button>
                    )}
                  </td>
                </tr>
              ))
            )}
          </tbody>
        </table>
      </div>
    </div>
  );
}
