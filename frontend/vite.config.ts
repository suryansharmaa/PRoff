import { defineConfig } from "vite";
import tailwindcss from "@tailwindcss/vite";
export default defineConfig({
  plugins: [tailwindcss()],
  build: {
    assetsInlineLimit: 0,
  },
  server: {
    proxy: Object.fromEntries(
      ["/api", "/oauth2", "/login", "/logout"].map((path) => [
        path,
        { target: "http://127.0.0.1:8080", changeOrigin: true },
      ]),
    ),
  },
});
