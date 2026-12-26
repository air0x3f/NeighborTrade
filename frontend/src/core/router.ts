import { createRouter, createWebHistory } from "vue-router";
import { auth, bootstrap, hasRole } from "./auth";
export const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: "/safety",
      component: () => import("../views/SafetyView.vue"),
      meta: { title: "安全与隐私", auth: true },
    },
    {
      path: "/recover",
      component: () => import("../views/RecoverView.vue"),
      meta: { title: "找回密码" },
    },
    {
      path: "/operations",
      component: () => import("../views/OperationsView.vue"),
      meta: { title: "运营工作台", roles: ["ADMIN", "AUDITOR", "OPERATOR"] },
    },
    {
      path: "/my/reports",
      component: () => import("../views/OperationsView.vue"),
      meta: { title: "我的举报", roles: ["USER"] },
    },
    {
      path: "/spaces",
      component: () => import("../views/SpacesView.vue"),
      meta: { title: "社区与附近" },
    },
    {
      path: "/negotiations/:id?",
      component: () => import("../views/NegotiationsView.vue"),
      meta: { title: "议价中心", roles: ["USER"] },
    },
    {
      path: "/demands/:id?",
      component: () => import("../views/DemandsView.vue"),
      meta: { title: "求购与求换" },
    },
    {
      path: "/confirmation/:id",
      component: () => import("../views/ConfirmationView.vue"),
      meta: { title: "交易确认凭证", roles: ["USER", "ADMIN"] },
    },
    {
      path: "/people/:id",
      component: () => import("../views/PeopleView.vue"),
      meta: { title: "公开主页" },
    },
    {
      path: "/social",
      component: () => import("../views/SocialView.vue"),
      meta: { title: "关注与粉丝", roles: ["USER"] },
    },
    {
      path: "/moderation",
      component: () => import("../views/ModerationView.vue"),
      meta: { title: "社区审核", roles: ["AUDITOR", "ADMIN"] },
    },
    {
      path: "/",
      component: () => import("../views/MarketView.vue"),
      meta: { title: "商品大厅" },
    },
    {
      path: "/login",
      component: () => import("../views/AuthView.vue"),
      meta: { title: "登录" },
    },
    {
      path: "/register",
      component: () => import("../views/AuthView.vue"),
      meta: { title: "注册" },
    },
    {
      path: "/products/:id",
      component: () => import("../views/ProductView.vue"),
      meta: { title: "商品详情" },
    },
    {
      path: "/my/products",
      component: () => import("../views/MyProductsView.vue"),
      meta: { title: "我的发布", roles: ["USER"] },
    },
    {
      path: "/publish/:id?",
      component: () => import("../views/ProductFormView.vue"),
      meta: { title: "发布与编辑", roles: ["USER"] },
    },
    {
      path: "/manage/:id",
      component: () => import("../views/ManageProductView.vue"),
      meta: { title: "管理商品", roles: ["USER"] },
    },
    {
      path: "/trades",
      component: () => import("../views/TradesView.vue"),
      meta: { title: "预约与交易", roles: ["USER"] },
    },
    {
      path: "/trades/:id",
      component: () => import("../views/TradeView.vue"),
      meta: { title: "交易详情", roles: ["USER"] },
    },
    {
      path: "/favorites",
      component: () => import("../views/SavedView.vue"),
      meta: { title: "我的收藏", roles: ["USER"] },
    },
    {
      path: "/footprints",
      component: () => import("../views/SavedView.vue"),
      meta: { title: "浏览足迹", roles: ["USER"] },
    },
    {
      path: "/analytics",
      component: () => import("../views/AnalyticsView.vue"),
      meta: { title: "商品数据分析", roles: ["USER"] },
    },
    {
      path: "/chat",
      component: () => import("../views/ChatView.vue"),
      meta: { title: "私聊消息", roles: ["USER"] },
    },
    {
      path: "/chat-reports",
      component: () => import("../views/ChatReports.vue"),
      meta: { title: "聊天举报", roles: ["ADMIN"] },
    },
    {
      path: "/messages",
      component: () => import("../views/MessagesView.vue"),
      meta: { title: "消息中心", roles: ["USER"] },
    },
    {
      path: "/trade-coordination",
      component: () => import("../views/TradeCoordinationView.vue"),
      meta: { title: "候补与交接", roles: ["USER"] },
    },
    {
      path: "/reviews",
      component: () => import("../views/ReviewsView.vue"),
      meta: { title: "我的评价", roles: ["USER"] },
    },
    {
      path: "/account",
      component: () => import("../views/AccountView.vue"),
      meta: { title: "我的账户", auth: true },
    },
    {
      path: "/assistant",
      component: () => import("../views/AssistantView.vue"),
      meta: { title: "AI 助手", auth: true },
    },
    {
      path: "/account/access",
      component: () => import("../views/AccessView.vue"),
      meta: { title: "账户权限", auth: true },
    },
    {
      path: "/audit/:id?",
      component: () => import("../views/AuditView.vue"),
      meta: { title: "商品审核", roles: ["AUDITOR", "ADMIN"] },
    },
    {
      path: "/platform/review/:id?",
      component: () => import("../views/PlatformReviewView.vue"),
      meta: { title: "取消审查队列", roles: ["ADMIN"] },
    },
    {
      path: "/exchanges/new",
      name: "exchange-new",
      component: () => import("../views/ExchangesView.vue"),
      meta: { title: "提出换物", roles: ["USER"] },
    },
    {
      path: "/exchanges/:id?",
      component: () => import("../views/ExchangesView.vue"),
      meta: { title: "完整换物", roles: ["USER"] },
    },
    {
      path: "/governance",
      component: () => import("../views/GovernanceHubView.vue"),
      meta: { title: "帮助与平台处理", roles: ["USER", "ADMIN"] },
    },
    {
      path: "/governance/:kind/:id",
      component: () => import("../views/GovernanceDetailView.vue"),
      meta: { title: "案件与权利记录", roles: ["USER", "ADMIN"] },
    },
    { path: "/:pathMatch(.*)*", redirect: "/" },
  ],
});
router.beforeEach(async (to) => {
  await bootstrap();
  const roles = to.meta.roles as string[] | undefined;
  if ((roles || to.meta.auth) && !auth.user)
    return { path: "/login", query: { next: to.fullPath } };
  if (roles && !hasRole(...roles)) return "/";
  document.title = (String(to.meta.title) || "邻里易物") + " · 邻里易物";
});
