import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import tailwindcss from '@tailwindcss/vite';

export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: {
    port: 5173,
    strictPort: true,
  },
  build: {
    chunkSizeWarningLimit: 700,
    rollupOptions: {
      output: {
        manualChunks: {
          react: ['react', 'react-dom'],
          posthog: ['posthog-js', '@posthog/react'],
          pdfjs: ['pdfjs-dist'],
          'pdf-lib': ['pdf-lib'],
          office: ['docx', 'mammoth'],
        },
      },
    },
  },
});
