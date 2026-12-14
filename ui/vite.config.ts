import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

// Tauri 2 expects: frontendDist -> ui/dist, devUrl -> http://localhost:5173
export default defineConfig({
  plugins: [react()],
  base: "./",
  clearScreen: false,
  server: {
    port: 5173,
    strictPort: true,
  },
  build: {
    outDir: "dist",
    target: "chrome105",
    sourcemap: false,
  },
});
