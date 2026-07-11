import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

function apiProxy(target) {
  return {
    target,
    changeOrigin: true,
    configure(proxy) {
      proxy.on("proxyReq", (request) => request.removeHeader("origin"));
    },
  };
}

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    strictPort: true,
    proxy: {
      "/api/crawler": apiProxy("http://localhost:8081"),
      "/api": apiProxy("http://localhost:8080"),
    },
  },
});
