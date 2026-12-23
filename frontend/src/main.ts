import './assets/main.css'

import { createApp } from 'vue'
import { createPinia } from 'pinia'
import ElementPlus from 'element-plus'
import 'element-plus/dist/index.css'
import App from './App.vue'
import router from './router'

const app = createApp(App)
app.use(createPinia()) // 状态管理：user store 依赖它，必须先于 router 挂载
app.use(router)
app.use(ElementPlus)
app.mount('#app')
