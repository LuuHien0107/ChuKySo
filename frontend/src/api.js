import axios from 'axios';

const api = axios.create({
  baseURL: '/api',
});

api.interceptors.request.use((config) => {
  const token = localStorage.getItem('token');
  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

export const register = (data) => api.post('/auth/register', data);
export const login = (data) => api.post('/auth/login', data);
export const uploadDocument = (file) => {
  const formData = new FormData();
  formData.append('file', file);
  return api.post('/documents/upload', formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
  });
};
export const listDocuments = () => api.get('/documents');
export const signDocuments = (documentIds, pin) =>
  api.post('/documents/sign', { documentIds, pin });
export const getSigningStatus = (traceId) => api.get(`/documents/status/${traceId}`);
export const downloadSigned = (id) =>
  api.get(`/documents/${id}/download`, { responseType: 'blob' });

export const adminListUsers = () => api.get('/admin/users');
export const adminLockUser = (id) => api.put(`/admin/users/${id}/lock`);
export const adminUnlockUser = (id) => api.put(`/admin/users/${id}/unlock`);
export const adminListUserDocuments = (userId) => api.get(`/admin/users/${userId}/documents`);
export const adminListSigningLogs = () => api.get('/admin/signing-logs');

export default api;
