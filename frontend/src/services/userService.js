import { invalidateAuthSession, userClient } from './axiosClient';

export const userService = {
    getProfile: async () => {
        return userClient.get('/api/user/me');
    },

    logout: async () => {
        const refreshToken = localStorage.getItem('refresh_token');
        const accessToken = localStorage.getItem('access_token');
        invalidateAuthSession();
        const requestLogout = (token, refresh) => userClient.post('/api/user/logout', { refreshToken: refresh || '' }, {
            // /api/user/logout is an authenticated route: use an explicit token (the request interceptor honours
            // config.accessToken). No refresh token remains locally, so the response interceptor cannot loop.
            accessToken: token,
        });
        try {
            try {
                return await requestLogout(accessToken, refreshToken);
            } catch (error) {
                // Expired access token but a live refresh token: rotate once, then revoke the rotated session so
                // sign-out is really confirmed by the server instead of silently leaving a session behind.
                if (error?.response?.status !== 401 || !refreshToken) throw error;
                const rotated = await userClient.post('/api/user/refresh', { refreshToken }, { skipAuth: true, _isRefresh: true });
                return await requestLogout(rotated?.accessToken, rotated?.refreshToken);
            }
        } catch (error) {
            // The local session is already cleared, but the server did not confirm the revocation: say so on the login screen.
            sessionStorage.setItem('logout_notice', 'Bạn đã đăng xuất trên thiết bị này, nhưng máy chủ chưa xác nhận việc thu hồi phiên. Hãy đổi mật khẩu nếu bạn lo ngại về bảo mật.');
            throw error;
        } finally {
            invalidateAuthSession();
        }
    },

    refreshToken: async (token) => {
        const refreshToken = token || localStorage.getItem('refresh_token');
        if (!refreshToken) {
            throw new Error('Không tìm thấy refresh token.');
        }
        return userClient.post('/api/user/refresh', { refreshToken }, { skipAuth: true, _isRefresh: true });
    },

    resendVerificationEmail: async () => {
        return userClient.post('/api/user/email/verify/resend', {});
    },

    verifyEmail: async (token) => {
        // token lấy từ URL params (?token=...)
        return userClient.post('/api/user/email/verify', { token });
    },

    forgotPassword: async (email) => {
        return userClient.post('/api/user/password/forgot', { email });
    },

    resetPassword: async ({ token, newPassword }) => {
        return userClient.post('/api/user/password/reset', {
            token,
            newPassword,
        });
    },
};
