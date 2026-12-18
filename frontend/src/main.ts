import { createApp } from "vue";
import ElementPlus from "element-plus";
import zhCn from "element-plus/es/locale/lang/zh-cn";
import "element-plus/dist/index.css";
import "./style.css";
import "./community.css";
import App from "./App.vue";
import { router } from "./core/router";
createApp(App).use(ElementPlus, { locale: zhCn }).use(router).mount("#app");
