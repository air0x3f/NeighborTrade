<script setup lang="ts">
import { ref, computed, onMounted, watch, reactive } from "vue";
import { useRouter } from "vue-router";
import { ElMessage, ElMessageBox } from "element-plus";
import { api } from "../core/api";
import { hasRole } from "../core/auth";
import { date, errorText } from "../core/display";
import type { GovernanceRecord } from "../core/governance";
import { punishmentNames } from "../core/governance";
import type { Page, Id } from "../core/models";
import StateTag from "../components/StateTag.vue";
const router = useRouter(),
  kind = ref("cases"),
  rows = ref<GovernanceRecord[]>([]),
  page = ref(1),
  total = ref(0),
  busy = ref(false),
  error = ref(""),
  search = ref("");
const users = ref<GovernanceRecord[]>([]),
  associationOpen = ref(false),
  roleOpen = ref(false),
  chosen = ref<GovernanceRecord | null>(null),
  newRole = ref("AUDITOR");
const form = reactive({
  primaryUserId: "",
  suspectedUserId: "",
  signal: "PHONE",
  reason: "",
  evidenceSummary: "",
});
const tabs = computed(() => [
  { key: "cases", label: "平台案件" },
  { key: "appeals", label: hasRole("ADMIN") ? "申诉处理" : "我的申诉" },
  { key: "punishments", label: "处罚与限制" },
  { key: "association-cases", label: "账号关联审查" },
  ...(hasRole("ADMIN")
    ? [
        { key: "users", label: "用户与角色" },
        { key: "audit", label: "审计记录" },
        { key: "calendars", label: "工作日日历" },
      ]
    : []),
]);
const paths: Record<string, string> = {
  cases: "/api/cases",
  appeals: "/api/appeals",
  punishments: "/api/punishments",
  "association-cases": "/api/association-cases",
  users: "/api/admin/users",
  audit: "/api/admin/audit-logs",
  calendars: "/api/admin/calendars",
};
const titles: Record<string, string> = {
  cases: "平台案件",
  appeals: hasRole("ADMIN") ? "申诉处理队列" : "我的申诉",
  punishments: "处罚与权限记录",
  "association-cases": "账号关联人工审查",
  users: "用户与角色管理",
  audit: "平台操作审计",
  calendars: "法定工作日日历",
};
async function load() {
  busy.value = true;
  try {
    const result = await api<Page<GovernanceRecord> | GovernanceRecord[]>(
      paths[kind.value] +
        "?page=" +
        (page.value - 1) +
        "&size=20&search=" +
        encodeURIComponent(search.value),
    );
    rows.value = Array.isArray(result) ? result : result.content;
    total.value = Array.isArray(result) ? result.length : result.totalElements;
    error.value = "";
  } catch (e) {
    error.value = errorText(e);
  } finally {
    busy.value = false;
  }
}
function label(row: GovernanceRecord) {
  return (
    row.title ||
    row.displayName ||
    row.caseNo ||
    row.appealNo ||
    punishmentNames[row.punishmentType || ""] ||
    row.actionType ||
    row.sourceTitle ||
    "记录"
  );
}
async function association() {
  try {
    users.value = (
      await api<Page<GovernanceRecord>>("/api/admin/users?size=100")
    ).content;
    associationOpen.value = true;
  } catch (e) {
    ElMessage.error(errorText(e));
  }
}
async function submitAssociation() {
  if (
    !form.primaryUserId ||
    !form.suspectedUserId ||
    !form.reason.trim() ||
    !form.evidenceSummary.trim()
  )
    return ElMessage.warning("请填写双方账号、可核验线索及材料说明");
  busy.value = true;
  try {
    const id = await api<Id>("/api/admin/association-cases", "POST", form);
    associationOpen.value = false;
    await router.push("/governance/association-cases/" + id);
  } catch (e) {
    ElMessage.error(errorText(e));
  } finally {
    busy.value = false;
  }
}
function role(row: GovernanceRecord) {
  chosen.value = row;
  roleOpen.value = true;
}
async function grant() {
  if (!chosen.value) return;
  try {
    await ElMessageBox.confirm(
      "确认向该账号授予所选角色？授予记录将留痕，受限账号不能被授予管理角色。",
      "角色授权",
      { type: "warning" },
    );
  } catch {
    return;
  }
  busy.value = true;
  try {
    await api("/api/admin/users/" + chosen.value.id + "/roles", "POST", {
      role: newRole.value,
    });
    roleOpen.value = false;
    ElMessage.success("已授权；对方刷新页面后可看到新入口");
    await load();
  } catch (e) {
    ElMessage.error(errorText(e));
  } finally {
    busy.value = false;
  }
}
watch(kind, () => {
  page.value = 1;
  search.value = "";
  void load();
});
async function verifySource(year?: number) {
  if (!year) return;
  busy.value = true;
  try {
    const result = await api<{
      reachable: boolean;
      matchesReviewedPage: boolean;
    }>("/api/admin/calendars/" + year + "/verify-source", "POST");
    if (result.reachable)
      ElMessage.success(
        result.matchesReviewedPage
          ? "官方页面可访问，指纹与已审阅页面一致"
          : "官方页面可访问，但内容发生变化，请人工核对日历",
      );
    else
      ElMessage.warning(
        "官方来源暂不可达，现有日历与截止时间保持不变；核验结果已记录",
      );
  } catch (e) {
    ElMessage.error(errorText(e));
  } finally {
    busy.value = false;
  }
}
onMounted(load);
</script>
<template>
  <div class="page-heading">
    <span class="eyebrow">帮助、权利与平台处理</span>
    <h1>每一步处理，都有依据。</h1>
    <p>
      通知成功送达后才启动个人回应期限；未回复不会自动代表同意或有责任。受限账号仍可查看本人材料、历史和申诉。
    </p>
  </div>
  <section class="panel">
    <h2>如何处理交易分歧</h2>
    <p>
      已接受或已完成交易可从交易详情申请平台处理。取消协商48小时无人处理时，会自动转入平台案件；双方分别获得说明与举证机会。
    </p>
    <p>
      对最终责任决定，可在成功通知后的7个自然日内申诉。申诉审核及新证据复审采用法定工作日；每次延期都需要理由并保留历史。
    </p>
    <div class="button-row">
      <RouterLink to="/trades" class="button-link secondary"
        >查看本人交易</RouterLink
      ><RouterLink to="/messages" class="button-link secondary"
        >查看通知</RouterLink
      ><RouterLink to="/account/access" class="button-link secondary"
        >账户权限</RouterLink
      >
    </div>
  </section>
  <section class="panel section-gap" v-loading="busy">
    <el-tabs v-model="kind"
      ><el-tab-pane
        v-for="t in tabs"
        :key="t.key"
        :name="t.key"
        :label="t.label"
    /></el-tabs>
    <div class="page-heading">
      <h2>{{ titles[kind] }}</h2>
      <el-button
        v-if="kind === 'association-cases' && hasRole('ADMIN')"
        @click="association"
        >启动人工关联审查</el-button
      ><el-button @click="load">刷新</el-button>
    </div>
    <el-form
      v-if="kind === 'users'"
      inline
      @submit.prevent="
        page = 1;
        load();
      "
      ><el-form-item label="账号或昵称"
        ><el-input v-model="search" maxlength="100" clearable /></el-form-item
      ><el-button native-type="submit">搜索</el-button></el-form
    >
    <el-alert v-if="error" :title="error" type="error" :closable="false" />
    <el-empty v-if="!rows.length && !error && !busy" description="暂无记录" />
    <div class="record-list">
      <article v-for="row in rows" :key="row.id" class="record-row">
        <div>
          <h3>
            <RouterLink
              v-if="
                [
                  'cases',
                  'appeals',
                  'punishments',
                  'association-cases',
                ].includes(kind)
              "
              :to="'/governance/' + kind + '/' + row.id"
              >{{ label(row) }}</RouterLink><template v-else>{{
              label(row)
            }}</template>
          </h3>
          <p v-if="row.reason">{{ row.reason }}</p>
          <p v-if="row.summary" class="pre-wrap">{{ row.summary }}</p>
          <p v-if="kind === 'users'" class="muted">
            {{ row.username }} · {{ row.roleCodes }}
          </p>
          <p v-if="kind === 'calendars'" class="muted">
            {{ row.calendarYear }}年 · 已覆盖{{
              row.coveredDays
            }}天；包含法定节假日和调休上班日
          </p>
          <a
            v-if="kind === 'calendars' && row.sourceUrl"
            :href="row.sourceUrl"
            target="_blank"
            rel="noopener noreferrer"
            >查看官方来源</a
          >
          <p v-if="row.createdAt || row.openedAt" class="muted">
            {{ date(row.createdAt || row.openedAt) }}
          </p>
        </div>
        <div>
          <StateTag :value="row.status" /><el-button
            v-if="kind === 'calendars'"
            text
            @click="verifySource(row.calendarYear)"
            >核验官方来源</el-button
          ><el-button v-if="kind === 'users'" text @click="role(row)"
            >授予角色</el-button
          >
        </div>
      </article>
    </div>
    <el-pagination
      v-if="kind !== 'calendars' && total > 20"
      v-model:current-page="page"
      :page-size="20"
      :total="total"
      layout="prev,pager,next"
      @current-change="load"
    />
  </section>
  <el-dialog
    v-model="associationOpen"
    title="启动账号关联人工审查"
    width="min(600px,94vw)"
    ><p>
      原账号须已有生效的永久限制。只凭IP或设备不能立案或认定；初始人工审查48小时，最多再延长一次48小时。
    </p>
    <el-form label-position="top" @submit.prevent="submitAssociation"
      ><el-form-item label="原受限账号" required
        ><el-select v-model="form.primaryUserId" filterable
          ><el-option
            v-for="u in users"
            :key="u.id"
            :label="u.displayName + ' · ' + u.username"
            :value="u.id" /></el-select
      ></el-form-item>
      <el-form-item label="疑似规避限制的新账号" required
        ><el-select v-model="form.suspectedUserId" filterable
          ><el-option
            v-for="u in users"
            :key="u.id"
            :label="u.displayName + ' · ' + u.username"
            :value="u.id" /></el-select
      ></el-form-item>
      <el-form-item label="可核验线索"
        ><el-select v-model="form.signal"
          ><el-option label="手机号相关历史材料" value="PHONE" /><el-option
            label="邮箱相关历史材料"
            value="EMAIL" /></el-select
      ></el-form-item>
      <el-form-item label="审查理由" required
        ><el-input
          v-model="form.reason"
          type="textarea"
          maxlength="9000" /></el-form-item
      ><el-form-item label="已有线索、材料及来源" required
        ><el-input
          v-model="form.evidenceSummary"
          type="textarea"
          maxlength="10000"
      /></el-form-item>
      <el-button type="primary" native-type="submit" :loading="busy"
        >建立案件并通知双方</el-button
      ></el-form
    ></el-dialog
  >
  <el-dialog v-model="roleOpen" title="授予用户角色" width="min(480px,94vw)"
    ><p>{{ chosen?.displayName }} · {{ chosen?.username }}</p>
    <el-select v-model="newRole"
      ><el-option label="运营人员" value="OPERATOR" /><el-option
        label="商品审核员"
        value="AUDITOR" /><el-option label="管理员" value="ADMIN" /><el-option
        label="普通交易用户"
        value="USER" /></el-select
    ><template #footer
      ><el-button @click="roleOpen = false">取消</el-button
      ><el-button type="primary" :loading="busy" @click="grant"
        >确认授予</el-button
      ></template
    ></el-dialog
  >
</template>
<style scoped>
.record-row {
  display: flex;
  justify-content: space-between;
  gap: 16px;
  padding: 20px 0;
  border-bottom: 1px solid #e5e9e6;
}
.record-row > div:first-child {
  min-width: 0;
}
.record-row p {
  overflow-wrap: anywhere;
}
.pre-wrap {
  white-space: pre-wrap;
}
.el-select {
  width: 100%;
}
@media (max-width: 600px) {
  .record-row {
    flex-direction: column;
  }
}
</style>
