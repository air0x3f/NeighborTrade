import { defineConfig } from "vite";
import vue from "@vitejs/plugin-vue";
const proxy = {
  "/api": {
    target: process.env.NEIGHBORTRADE_API || "http://127.0.0.1:18080",
    changeOrigin: false,
    ws: true,
  },
};
export default defineConfig({
  plugins: [vue()],
  server: { host: "127.0.0.1", port: 5173, strictPort: true, proxy },
  preview: { host: "127.0.0.1", port: 4173, strictPort: true, proxy },
  build: { chunkSizeWarningLimit: 1500 },
});
