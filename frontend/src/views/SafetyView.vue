<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { useRouter } from "vue-router";
import { ElMessageBox } from "element-plus";
import { api } from "../core/api";
import { auth, hasRole, logout } from "../core/auth";
import {
  privacyFrom,
  privacyLabels,
  reviewActions,
  type Privacy,
} from "../core/safety";
import { errorText, passwordIssue } from "../core/display";
type Session = {
  sessionKey: string;
  device: string;
  issued: string;
  here: boolean;
  active: boolean;
};
type Center = { mail: boolean; verified: boolean; sessions: Session[] };
type Risk = {
  id: string;
  state: string;
  signal_code: string;
  created_at: string;
  expires_at: string;
  live: boolean;
  reason?: string;
  previousReviewer: boolean;
};
type Closure = {
  demo: boolean;
  history: { state: string; due_at: string }[];
  blockers: string[];
  cleanup: { sessions: number; searches: number; footprints: number };
};
const router = useRouter(),
  busy = ref(false),
  info = ref(""),
  err = ref(""),
  password = ref(""),
  email = ref(""),
  code = ref(""),
  next = ref(""),
  page = ref(0),
  riskPage = ref(0),
  queue = ref(false),
  center = ref<Center>(),
  prefs = ref<Privacy>(),
  closure = ref<Closure>(),
  risks = ref<Risk[]>([]);
const closing = computed(() =>
  ["WAITING", "BLOCKED"].includes(closure.value?.history[0]?.state || ""),
);
const labels: Record<string, string> = {
  WAITING: "等待期",
  BLOCKED: "受保护",
  WITHDRAWN: "已撤回",
  CLOSED: "已注销",
  OPEN: "待初审",
  WARNED: "发送提醒",
  APPEALED: "申请复核",
  REVERSED: "撤销提醒",
  UPHELD: "维持提醒",
};
function tellTabs() {
  if (typeof BroadcastChannel !== "undefined") {
    const ch = new BroadcastChannel("nt-safety");
    ch.postMessage("recheck");
    ch.close();
  }
}
async function run(fn: () => Promise<void>) {
  if (busy.value) return;
  busy.value = true;
  err.value = "";
  info.value = "";
  try {
    await fn();
  } catch (e) {
    if (e !== "cancel" && e !== "close") err.value = errorText(e);
  } finally {
    busy.value = false;
    password.value = "";
    code.value = "";
    next.value = "";
  }
}
async function load() {
  const [c, p, l, r] = await Promise.all([
    api<Center>("/api/safety?page=" + page.value),
    api<Record<string, unknown>>("/api/safety/privacy"),
    api<Closure>("/api/safety/closure"),
    api<Risk[]>(
      "/api/safety/risks?queue=" + queue.value + "&page=" + riskPage.value,
    ),
  ]);
  center.value = c;
  prefs.value = privacyFrom(p);
  closure.value = l;
  risks.value = r;
}
onMounted(() => run(load));
function reload() {
  void run(load);
}
function action(
  path: string,
  body: Record<string, unknown> = {},
  confirm = "",
  exit = false,
) {
  void run(async () => {
    if (confirm)
      await ElMessageBox.confirm(confirm, "确认操作", {
        type: "warning",
        confirmButtonText: "继续",
        cancelButtonText: "取消",
      });
    if (path === "password" && passwordIssue(next.value))
      throw new Error("新密码需 8 至 64 个字符，最多 72 字节。");
    const result = await api<unknown>("/api/safety/" + path, "POST", body);
    if (result === false) {
      err.value = "凭据无效或已过期。";
      return;
    }
    if (path === "export") {
      const url = URL.createObjectURL(
        new Blob([JSON.stringify(result, null, 2)], {
          type: "application/json",
        }),
      );
      const a = document.createElement("a");
      a.href = url;
      a.download = "我的资料摘要.json";
      a.click();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
    }
    tellTabs();
    if (exit) {
      logout();
      await router.replace("/login");
      return;
    }
    await load();
    info.value =
      path === "verify" && !body.code
        ? "如可发送，请查看隔离邮箱，凭据十分钟内有效。"
        : path === "risks/check"
          ? "本次新增提醒 " + result + " 条。"
          : "操作已完成。";
  });
}
async function decide(r: Risk, d: string) {
  try {
    const { value } = await ElMessageBox.prompt(
      "请简述理由，不要填写联系方式或凭据。",
      labels[d],
      {
        inputPattern: /^.{1,300}$/,
        inputErrorMessage: "请输入 1 至 300 字。",
        confirmButtonText: "提交",
        cancelButtonText: "取消",
      },
    );
    action("risks/" + r.id, {
      action: d,
      reason: value,
      password: password.value,
    });
  } catch {
    return;
  }
}
</script>
<template>
  <main class="safe" :aria-busy="busy">
    <header>
      <div>
        <h1>安全与隐私</h1>
        <p>{{ auth.user?.displayName }} · 登录设备与资料使用范围</p>
      </div>
      <el-button :loading="busy" @click="reload">刷新</el-button>
    </header>
    <p v-if="err" role="alert">{{ err }}</p>
    <p v-if="info" role="status">{{ info }}</p>
    <div v-if="center && prefs && closure" class="panels">
      <section>
        <h2>登录与验证</h2>
        <p>
          改密、设备管理、邮箱验证、导出、注销和复核需要输入当前密码。操作后自动清空。
        </p>
        <el-input
          v-model="password"
          type="password"
          autocomplete="current-password"
          placeholder="当前密码"
          aria-label="当前密码"
        />
        <el-input
          v-model="next"
          type="password"
          autocomplete="new-password"
          placeholder="新密码"
          aria-label="新密码"
        />
        <el-button
          type="primary"
          :disabled="busy || !password || !next"
          @click="
            action(
              'password',
              { password, next },
              '更改后所有设备都需要重新登录。',
              true,
            )
          "
          >更改密码</el-button
        >
        <div class="buttons" v-if="hasRole('ADMIN')">
          <el-button
            :disabled="busy || !password"
            @click="action('reauth', { password })"
            >复验运营导出权限</el-button
          >
          <RouterLink to="/operations">返回运营工作台</RouterLink>
          <small>复验后十五分钟内可发起导出，下载票据五分钟有效。</small>
        </div>
        <h3>邮箱 · {{ center.verified ? "已验证" : "未验证" }}</h3>
        <template v-if="center.mail">
          <p>邮件仅投递至演示环境的隔离收件箱。</p>
          <el-input
            v-model.trim="email"
            placeholder="注册邮箱"
            aria-label="注册邮箱"
          />
          <el-input
            v-model.trim="code"
            type="password"
            autocomplete="one-time-code"
            placeholder="收到邮件后填写凭据"
            aria-label="邮件凭据"
          />
          <el-button
            :disabled="busy || !password || !email"
            @click="
              action('verify', { email, password, code: code || undefined })
            "
            >{{ code ? "确认验证" : "发送验证邮件" }}</el-button
          >
        </template>
        <p v-else>邮件服务未配置，暂不能验证或重置密码。</p>
      </section>
      <section>
        <h2>近期登录</h2>
        <p>设备名称仅供参考，时间为 UTC。</p>
        <div class="list">
          <div v-for="v in center.sessions" :key="v.sessionKey" class="line">
            <span
              ><strong>{{ v.device }} {{ v.here ? "· 当前设备" : "" }}</strong
              ><br />{{ v.issued }}</span
            >
            <el-button
              v-if="v.active"
              :disabled="busy || (!v.here && !password)"
              @click="
                action(
                  v.here ? 'logout' : 'revoke',
                  { scope: 'ONE', key: v.sessionKey, password },
                  '确认退出此设备？',
                  !!v.here,
                )
              "
              >退出</el-button
            ><small v-else>已失效</small>
          </div>
        </div>
        <div class="buttons">
          <el-button
            :disabled="busy || !page"
            @click="
              page--;
              reload();
            "
            >上一页</el-button
          ><el-button
            :disabled="busy || center.sessions.length < 20"
            @click="
              page++;
              reload();
            "
            >下一页</el-button
          >
        </div>
        <div class="buttons">
          <el-button
            :disabled="busy || !password"
            @click="
              action(
                'revoke',
                { password, scope: 'OTHERS' },
                '其他设备将退出。',
              )
            "
            >退出其他设备</el-button
          >
          <el-button
            :disabled="busy || !password"
            @click="
              action(
                'revoke',
                { password, scope: 'ALL' },
                '当前设备也将退出。',
                true,
              )
            "
            >全部退出</el-button
          >
        </div>
      </section>
      <section>
        <h2>隐私选择</h2>
        <p>关闭搜索记录或足迹并保存会清除对应历史。AI 仍需逐次同意。</p>
        <label class="line" v-for="(text, k) in privacyLabels" :key="k"
          >{{ text }}<el-switch v-model="prefs[k]" :aria-label="text"
        /></label>
        <div class="buttons">
          <el-button
            type="primary"
            :disabled="busy"
            @click="
              action(
                'privacy',
                { ...prefs },
                '确认应用选择并清除已关闭的历史记录？',
              )
            "
            >保存选择</el-button
          >
          <el-button
            :disabled="busy || !password"
            @click="action('export', { password })"
            >导出脱敏摘要</el-button
          >
        </div>
        <p>
          <RouterLink to="/social">公开资料与关注</RouterLink> ·
          <RouterLink to="/spaces">位置与社区</RouterLink> ·
          <RouterLink to="/exchanges">换物匹配</RouterLink>
        </p>
        <el-button
          :disabled="busy"
          @click="
            action(
              'minimize',
              {},
              '将隐藏公开资料选项并关闭关注提醒与匹配推送。',
            )
          "
          >收紧公开范围与推送</el-button
        >
      </section>
      <section>
        <h2>注销前检查</h2>
        <p>
          申请后隐藏主页，暂停新增业务，保留履约、举证和申诉。{{
            closure.demo
              ? "本专用演示账号等待 60 秒，期满无阻塞时不可逆匿名化。"
              : "等待期为七天，正式清理尚未启用，等待期间可撤回。"
          }}
        </p>
        <p>
          清理预览 · 登录 {{ closure.cleanup.sessions }} 条，搜索
          {{ closure.cleanup.searches }} 条，足迹
          {{ closure.cleanup.footprints }} 条。交易与证据保留。
        </p>
        <p v-for="item in closure.blockers" :key="item">需处理 · {{ item }}</p>
        <p v-if="!closure.blockers.length">未发现当前检查范围内的阻塞项。</p>
        <p>
          <RouterLink to="/trades">继续履约</RouterLink> ·
          <RouterLink to="/governance">举证与申诉</RouterLink> ·
          <RouterLink to="/account/access">权限说明</RouterLink>
        </p>
        <el-button
          :disabled="busy || !password"
          @click="
            action(
              'closure/' + (closing ? 'withdraw' : 'request'),
              { password },
              closing ? '确认撤回注销申请？' : '已了解影响，确认申请注销？',
            )
          "
          >{{ closing ? "撤回申请" : "申请注销" }}</el-button
        >
        <p v-for="h in closure.history" :key="h.due_at">
          {{ labels[h.state] }} · 等待截止 {{ h.due_at }} UTC
        </p>
      </section>
      <section class="wide">
        <h2>风险提示与复核</h2>
        <p>提示不直接影响权限。初审后可在有效期内申请另一位管理员复核。</p>
        <div class="buttons">
          <el-button :disabled="busy" @click="action('risks/check')"
            >检查近期行为</el-button
          >
          <el-button
            v-if="hasRole('ADMIN')"
            :disabled="busy"
            @click="
              queue = !queue;
              riskPage = 0;
              reload();
            "
            >{{ queue ? "我的记录" : "管理员待办" }}</el-button
          >
        </div>
        <p v-if="!risks.length">当前没有{{ queue ? "待办" : "风险提示" }}。</p>
        <div v-for="r in risks" :key="r.id" class="line">
          <span
            >{{ r.signal_code }} · {{ r.live ? labels[r.state] : "已过期" }} ·
            截止 {{ r.expires_at }} UTC<br />{{ r.reason }}</span
          >
          <div class="buttons">
            <el-button
              v-for="d in reviewActions(
                r.state,
                queue,
                !!r.previousReviewer,
                !!r.live,
              )"
              :key="d"
              :disabled="busy || !password"
              @click="decide(r, d)"
              >{{ labels[d] }}</el-button
            >
          </div>
        </div>
        <div class="buttons">
          <el-button
            :disabled="busy || !riskPage"
            @click="
              riskPage--;
              reload();
            "
            >上一页</el-button
          ><el-button
            :disabled="busy || risks.length < 20"
            @click="
              riskPage++;
              reload();
            "
            >下一页</el-button
          >
        </div>
      </section>
    </div>
  </main>
</template>
<style scoped>
.safe {
  max-width: 1100px;
  margin: auto;
  overflow-wrap: anywhere;
}
.safe header,
.line,
.buttons {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}
.buttons {
  justify-content: flex-start;
  margin: 14px 0;
}
.safe .el-button {
  margin: 0;
  max-width: 100%;
  white-space: normal;
  height: auto;
  min-height: 36px;
}
.panels {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 18px;
}
.panels section {
  padding: clamp(14px, 2vw, 24px);
  background: white;
  border: 1px solid #dce7e3;
  border-radius: 16px;
  min-width: 0;
}
.safe h2 {
  font-size: 19px;
  margin: 0 0 12px;
}
.safe p,
.line {
  font-size: 14px;
  line-height: 1.65;
  color: #455e58;
}
.safe a {
  color: #006858;
}
.line {
  border-bottom: 1px solid #e6ecea;
  padding: 10px 0;
}
.list {
  max-height: 320px;
  overflow: auto;
}
.safe .el-input {
  margin-bottom: 12px;
}
.wide {
  grid-column: 1/-1;
}
.safe [role="alert"] {
  color: #9e3625;
}
.safe [role="status"],
.safe [role="alert"] {
  position: sticky;
  top: 6px;
  z-index: 5;
  padding: 12px;
  background: #fff5de;
  border-radius: 8px;
}
@media (max-width: 800px) {
  .panels {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
