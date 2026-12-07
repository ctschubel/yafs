import { defineConfig, type ViteDevServer } from 'vite'
import vue from '@vitejs/plugin-vue'

const classificationPath = '/api/v1/admin/classification'
const categoryPath = `${classificationPath}/categories`
const proxy = {
  '/api/v1/reporting/': 'http://127.0.0.1:8084',
  '/api/v1/transactions/': 'http://127.0.0.1:8084',
  [`^${categoryPath}(?:\\?|$)`]: 'http://127.0.0.1:8083',
}

function installClassificationGuard(middlewares: ViteDevServer['middlewares']) {
  middlewares.use((request, response, next) => {
    const path = request.url?.split('?', 1)[0]
    if (path !== classificationPath && !path?.startsWith(classificationPath + '/')) {
      next()
      return
    }
    if (path !== categoryPath) {
      response.statusCode = 404
      response.end()
      return
    }
    if (request.method === 'GET' || request.method === 'HEAD') {
      next()
      return
    }
    response.statusCode = 405
    response.setHeader('Allow', 'GET, HEAD')
    response.end()
  })
}

export default defineConfig({
  plugins: [
    vue(),
    {
      name: 'classification-catalog-proxy',
      configureServer: server => installClassificationGuard(server.middlewares),
      configurePreviewServer: server => installClassificationGuard(server.middlewares),
    },
  ],
  server: { host: '127.0.0.1', proxy },
  preview: { host: '127.0.0.1', proxy },
})
