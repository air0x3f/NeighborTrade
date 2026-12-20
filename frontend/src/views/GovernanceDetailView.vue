<script setup lang="ts">
import ChatEvidence from "../components/ChatEvidence.vue";
import ChatRecords from "../components/ChatRecords.vue";
import { ref, reactive, computed, onMounted, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { ElMessage, ElMessageBox } from "element-plus";
import { api, downloadEvidence, asId } from "../core/api";
import { auth, hasRole } from "../core/auth";
import { date, errorText } from "../core/display";
import type { GovernanceRecord as Row } from "../core/governance";
import {
  phaseNames,
  outcomeNames,
  punishmentNames,
  scopeNames,
  penaltyActions,
  noticeNames,
} from "../core/governance";
import StateTag from "../components/StateTag.vue";
const route = useRoute(),
  router = useRouter(),
  record = ref<Row | null>(null),
  busy = ref(false),
  error = ref(""),
  dialog = ref(false),
  action = ref(""),
  selected = ref<Row | null>(null);
const evidenceChoices = ref<Row[]>([]),
  statement = ref(""),
  uploadDescription = ref(""),
  file = ref<File | null>(null),
  forReview = ref(false),
  discoveredAt = ref<Date | null>(null);
const kind = computed(() => String(route.params.kind)),
  id = computed(() => asId(route.params.id));
const kinds = [
  "cases",
  "appeals",
  "punishments",
  "association-cases",
  "reexaminations",
  "association-appeals",
  "association-reexaminations",
];
const admin = computed(
  () =>
    hasRole("ADMIN") &&
    !record.value?.parties?.some((p) => p.id === auth.user?.id) &&
    record.value?.userId !== auth.user?.id,
);
const participant = computed(
  () =>
    record.value?.parties?.some((p) => p.id === auth.user?.id) ||
    record.value?.primaryUserId === auth.user?.id ||
    record.value?.suspectedUserId === auth.user?.id,
);
const ownAppeal = computed(() => record.value?.appellantId === auth.user?.id);
const reviewKind = computed(
  () =>
    kind.value === "reexaminations" ||
    kind.value === "association-reexaminations",
);
const association = computed(() => kind.value.startsWith("association-"));
const caseHandler = computed(
  () =>
    admin.value &&
    (kind.value !== "cases" ||
      !record.value?.assignedAuditorId ||
      record.value.assignedAuditorId === auth.user?.id),
);
const assignees = ref<Row[]>([]);
const assigneeId = ref("");
const actionVersion = ref<number>();
const handoverLabels: Record<string, string> = {
  CHECK_IN: "签到",
  NO_SHOW: "未到场说明",
  REVIEW: "平台复核",
  SUPPORTED: "有材料支持",
  NOT_SUPPORTED: "材料不支持",
  INSUFFICIENT: "材料不足",
};
const titles: Record<string, string> = {
  cases: "平台案件",
  appeals: "申诉详情",
  punishments: "处罚与权限记录",
  "association-cases": "账号关联人工审查",
  reexaminations: "新证据复审",
  "association-appeals": "账号关联申诉",
  "association-reexaminations": "账号关联新证据复审",
};
const form = reactive({
  reason: "",
  basis: "",
  outcome: "UPHOLD",
  result: "NO_VIOLATION",
  subjectUserId: "",
  partyUserId: "",
  method: "IN_APP",
  contactOutcome: "REACHED",
  contactedAt: new Date(),
  approve: true,
  hours: 24,
  amount: 48,
  scope: "TRADING",
  punishmentType: "FEATURE_RESTRICTION",
  startAt: new Date(),
  endAt: new Date(Date.now() + 86400000),
  summary: "",
  discoveryExplanation: "",
  discoveredAt: new Date(),
  evidenceIds: [] as string[],
  status: "ACCEPTED",
});
async function load() {
  if (!kinds.includes(kind.value)) {
    error.value = "未找到该记录";
    return;
  }
  busy.value = true;
  try {
    record.value = await api<Row>("/api/" + kind.value + "/" + id.value);
    error.value = "";
  } catch (e) {
    error.value = errorText(e);
  } finally {
    busy.value = false;
  }
}
function person(user?: string) {
  if (!user) return "—";
  return (
    record.value?.parties?.find((p) => p.id === user)?.displayName ||
    (user === auth.user?.id ? "我" : "用户编号…" + user.slice(-6))
  );
}
function ownWindow(phase: string) {
  return record.value?.windows?.some(
    (w) =>
      w.subjectUserId === auth.user?.id &&
      w.phase === phase &&
      w.status === "PENDING" &&
      new Date(w.deadlineAt || "").getTime() > Date.now(),
  );
}
function canAppeal(decision: Row) {
  return (
    decision.subjectUserId === auth.user?.id &&
    record.value?.windows?.some(
      (w) =>
        w.ownerType === "CASE_DECISION" &&
        w.ownerId === decision.id &&
        w.phase === "APPEAL_WINDOW" &&
        w.status === "PENDING" &&
        new Date(w.deadlineAt || "").getTime() > Date.now(),
    )
  );
}
async function open(name: string, row?: Row) {
  actionVersion.value = record.value?.assignmentVersion;
  action.value = name;
  selected.value = row || null;
  form.reason = "";
  form.basis = "";
  form.outcome = name === "resolution" ? "MAINTAIN" : "UPHOLD";
  if (name === "handover-review") form.outcome = "INSUFFICIENT";
  if (name === "assignment") {
    assigneeId.value = "";
    if (record.value?.assignedAuditorId === auth.user?.id) {
      try {
        assignees.value = (
          await api<Row[]>("/api/admin/cases/" + id.value + "/assignees")
        ).filter((adminRow) => adminRow.id !== auth.user?.id);
      } catch (e) {
        ElMessage.error(errorText(e));
        return;
      }
    }
  }
  form.approve = true;
  form.status = "ACCEPTED";
  form.amount =
    row?.phase &&
    ["APPEAL_REVIEW", "REEXAM_ACCEPT", "REEXAM_REVIEW"].includes(row.phase)
      ? 5
      : 48;
  form.scope = record.value?.scopeCode || "TRADING";
  form.subjectUserId = record.value?.parties?.[0]?.id || "";
  form.partyUserId = form.subjectUserId;
  if (name === "new-evidence") {
    try {
      const parent = association.value
        ? await api<Row>(
            "/api/association-cases/" + record.value?.associationCaseId,
          )
        : await api<Row>("/api/cases/" + record.value?.disputeCaseId);
      evidenceChoices.value = (parent.evidences || []).filter(
        (e) => e.submitterId === auth.user?.id,
      );
      form.evidenceIds = [];
    } catch (e) {
      ElMessage.error(errorText(e));
      return;
    }
  }
  dialog.value = true;
}
async function sendStatement() {
  if (!statement.value.trim()) return;
  busy.value = true;
  try {
    await api("/api/" + kind.value + "/" + id.value + "/statements", "POST", {
      content: statement.value,
    });
    statement.value = "";
    ElMessage.success("陈述已保存，旧材料继续保留");
    await load();
  } catch (e) {
    ElMessage.error(errorText(e));
  } finally {
    busy.value = false;
  }
}
function chooseFile(event: Event) {
  file.value = (event.target as HTMLInputElement).files?.[0] || null;
}
async function upload() {
  if (!file.value || !uploadDescription.value.trim())
    return ElMessage.warning("请选择材料并填写说明");
  const data = new FormData();
  data.set("file", file.value);
  data.set("description", uploadDescription.value);
  let path = "/api/" + kind.value + "/" + id.value + "/evidences";
  if (forReview.value) {
    if (!discoveredAt.value)
      return ElMessage.warning("请填写实际发现或取得新证据的时间");
    data.set("discoveredAt", discoveredAt.value.toISOString());
    if (kind.value === "cases")
      path = "/api/cases/" + id.value + "/review-evidences";
  }
  busy.value = true;
  try {
    await api(path, "POST", data);
    file.value = null;
    uploadDescription.value = "";
    ElMessage.success("材料已保存，仅案件参与者和有权管理员可读取");
    await load();
  } catch (e) {
    ElMessage.error(errorText(e));
  } finally {
    busy.value = false;
  }
}
async function download(evidenceId: string) {
  try {
    await downloadEvidence(evidenceId);
  } catch (e) {
    ElMessage.error(errorText(e));
  }
}
async function reply() {
  if (!statement.value.trim()) return;
  const phase = ownWindow("COUNTERPARTY_REPLY")
    ? "COUNTERPARTY_REPLY"
    : "APPLICANT_REPLY";
  busy.value = true;
  try {
    await api("/api/" + kind.value + "/" + id.value + "/replies", "POST", {
      content: statement.value,
      phase,
    });
    statement.value = "";
    ElMessage.success("回应已提交");
    await load();
  } catch (e) {
    ElMessage.error(errorText(e));
  } finally {
    busy.value = false;
  }
}
async function submit() {
  if (!form.reason.trim())
    return ElMessage.warning("请填写具体理由，处理记录将留痕");
  if (busy.value) return;
  const current = record.value;
  if (!current) return;
  let path = "",
    body: unknown = {},
    destination = "";
  switch (action.value) {
    case "assignment":
      if (current.assignedAuditorId === auth.user?.id && !assigneeId.value) {
        return ElMessage.warning("请选择接手案件的管理员");
      }
      path = "/api/admin/cases/" + id.value + "/assignment";
      body = { assigneeId: assigneeId.value || null, reason: form.reason };
      break;
    case "handover-review":
      path = "/api/admin/cases/" + id.value + "/handover-reviews";
      body = {
        reportId: selected.value?.id,
        outcome: form.outcome,
        reason: form.reason,
      };
      break;
    case "contact":
      path = "/api/admin/cases/" + id.value + "/contacts";
      body = {
        partyUserId: form.partyUserId,
        method: form.method,
        outcome: form.contactOutcome,
        note: form.reason,
        contactedAt: form.contactedAt.toISOString(),
      };
      break;
    case "resolution":
      path = "/api/admin/cases/" + id.value + "/reservation-resolution";
      body = { outcome: form.outcome, reason: form.reason };
      break;
    case "decision":
      path = "/api/admin/cases/" + id.value + "/decisions";
      body = {
        subjectUserId: form.subjectUserId,
        result: form.result,
        explanation: form.reason,
        basis: form.basis,
      };
      break;
    case "appeal":
      path = "/api/decisions/" + selected.value?.id + "/appeals";
      body = { reason: form.reason };
      destination = "appeals";
      break;
    case "association-appeal":
      path = "/api/association-cases/" + id.value + "/appeals";
      body = { reason: form.reason };
      destination = "association-appeals";
      break;
    case "review":
      path = "/api/admin/" + kind.value + "/" + id.value + "/review";
      body = {
        outcome: form.outcome,
        result: form.result,
        reason: form.reason,
        basis: form.basis,
      };
      break;
    case "accept-review":
      path = "/api/admin/" + kind.value + "/" + id.value + "/accept";
      body = { approve: form.approve, reason: form.reason };
      break;
    case "new-evidence":
      path = "/api/" + kind.value + "/" + id.value + "/reexaminations";
      body = {
        reason: form.reason,
        summary: form.summary,
        discoveredAt: form.discoveredAt.toISOString(),
        discoveryExplanation: form.discoveryExplanation,
        evidenceIds: form.evidenceIds,
      };
      destination = association.value
        ? "association-reexaminations"
        : "reexaminations";
      break;
    case "extend":
      path =
        selected.value?.phase === "ASSOCIATION_REVIEW"
          ? "/api/admin/association-cases/" + id.value + "/extend"
          : "/api/admin/governance-windows/" + selected.value?.id + "/extend";
      body = { amount: form.amount, reason: form.reason };
      break;
    case "evidence-review":
      path = "/api/admin/evidences/" + selected.value?.id + "/review";
      body = { status: form.status, reason: form.reason };
      break;
    case "penalty":
      path = "/api/admin/punishments";
      body = {
        userId: selected.value?.subjectUserId,
        decisionId: selected.value?.id,
        punishmentType: form.punishmentType,
        scope: form.scope,
        reason: form.reason,
        startAt: form.startAt.toISOString(),
        endAt:
          form.punishmentType === "PERMANENT_BAN"
            ? null
            : form.endAt.toISOString(),
      };
      destination = "punishments";
      break;
    case "permanent-approval":
      path = "/api/admin/punishments/" + id.value + "/approval";
      body = { approve: form.approve, reason: form.reason };
      break;
    case "pause-request":
      path = "/api/admin/punishments/" + id.value + "/pause-requests";
      body = { scope: form.scope, reason: form.reason };
      break;
    case "pause-review":
      path = "/api/admin/punishment-pauses/" + selected.value?.id + "/review";
      body = { approve: form.approve, reason: form.reason, hours: form.hours };
      break;
    case "association-decision":
      path = "/api/admin/association-cases/" + id.value + "/decision";
      body = { approve: form.approve, reason: form.reason };
      break;
  }
  if (!path) return;
  if (kind.value === "cases" && typeof body === "object" && body) {
    body = { ...body, assignmentVersion: actionVersion.value };
  }
  try {
    await ElMessageBox.confirm(
      "请确认事实、对象和理由。提交后会保存处理历史并通知相关用户；不会将未回应自动认定为有责。",
      "确认提交",
      { type: "warning" },
    );
  } catch {
    return;
  }
  busy.value = true;
  try {
    const created = await api<string | null>(path, "POST", body);
    dialog.value = false;
    ElMessage.success("处理已记录");
    if (destination && created)
      await router.push("/governance/" + destination + "/" + created);
    else await load();
  } catch (e) {
    ElMessage.error(errorText(e));
    if (kind.value === "cases") {
      dialog.value = false;
      await load();
    }
  } finally {
    busy.value = false;
  }
}
onMounted(load);
watch(
  () => route.fullPath,
  () => {
    record.value = null;
    void load();
  },
);
</script>
<template>
  <RouterLink to="/governance" class="back-link"
    >返回平台处理与权利中心</RouterLink
  >
  <div class="page-heading">
    <span class="eyebrow">公平处理 · 保留历史</span>
    <h1>{{ titles[kind] }}</h1>
    <p>
      每个人有独立的成功通知和回应期限；未回复不代表同意，也不会自动判定责任。
    </p>
  </div>
  <el-alert v-if="error" :title="error" type="error" :closable="false" />
  <template v-if="record">
    <section class="panel" v-loading="busy">
      <StateTag :value="record.status" />
      <h2>
        {{
          record.title ||
          record.caseNo ||
          record.appealNo ||
          punishmentNames[record.punishmentType || ""] ||
          titles[kind]
        }}
      </h2>
      <p v-if="record.reason" class="pre-wrap">{{ record.reason }}</p>
      <p v-if="record.description" class="pre-wrap">{{ record.description }}</p>
      <p v-if="record.allegationReason" class="pre-wrap">
        审查线索：{{ record.allegationReason }}
      </p>
      <p v-if="record.evidenceSummary" class="pre-wrap">
        材料来源说明：{{ record.evidenceSummary }}
      </p>
      <p v-if="record.investigationConclusion" class="pre-wrap">
        原审查结论：{{ record.investigationConclusion }}
      </p>
      <p v-if="record.applicationReason" class="pre-wrap">
        申请理由：{{ record.applicationReason }}
      </p>
      <p v-if="record.newEvidenceSummary" class="pre-wrap">
        新证据摘要：{{ record.newEvidenceSummary }}
      </p>
      <p v-if="record.resultSummary" class="pre-wrap">
        处理结果：{{ record.resultSummary }}
      </p>
      <div v-if="record.parties?.length" class="button-row">
        <el-tag v-for="p in record.parties" :key="p.id"
          >{{ p.partyRole === "BUYER" ? "买方" : "卖方" }}：{{
            p.displayName
          }}</el-tag
        >
      </div>
      <div class="button-row section-gap">
        <RouterLink
          v-if="
            record.reservationId &&
            record.assignedAuditorId === auth.user?.id &&
            kind === 'cases'
          "
          :to="'/confirmation/' + record.reservationId"
          class="button-link secondary"
          >核对交易凭证</RouterLink
        ><RouterLink
          v-else-if="record.reservationId"
          :to="'/trades/' + record.reservationId"
          class="button-link secondary"
          >查看关联交易</RouterLink
        ><RouterLink
          v-if="record.disputeCaseId"
          :to="'/governance/cases/' + record.disputeCaseId"
          class="button-link secondary"
          >查看案件及补充新证据</RouterLink
        ><RouterLink
          v-if="record.associationCaseId"
          :to="'/governance/association-cases/' + record.associationCaseId"
          class="button-link secondary"
          >查看关联案件及材料</RouterLink
        ><el-button @click="load">刷新</el-button>
      </div>
      <template v-if="kind === 'punishments'"
        ><p>
          限制范围：{{ scopeNames[record.scopeCode || ""] || "—" }}；生效：{{
            date(record.startAt)
          }}；结束：{{
            record.endAt ? date(record.endAt) : "永久限制，无自动结束时间"
          }}
        </p>
        <p class="small-note">
          临时处罚到期按时间恢复；其他独立限制仍然有效。永久限制必须由两名不同管理员审核，尚待复核时不会生效。
        </p></template
      >
    </section>
    <section v-if="record.windows?.length" class="panel section-gap">
      <h2>各阶段期限</h2>
      <article v-for="w in record.windows" :key="w.id" class="record-row">
        <div>
          <strong>{{ phaseNames[w.phase || ""] || w.phase }}</strong>
          <p>{{ person(w.subjectUserId) }} · 截止：{{ date(w.deadlineAt) }}</p>
          <p class="muted">
            起算：{{ date(w.startedAt) }} · 已延期{{ w.extensionCount || 0 }}次
          </p>
        </div>
        <div>
          <StateTag :value="w.status" />
          <el-button
            v-if="
              caseHandler &&
              w.status === 'PENDING' &&
              !w.extensionCount &&
              [
                'EVIDENCE',
                'APPEAL_REVIEW',
                'REEXAM_ACCEPT',
                'REEXAM_REVIEW',
                'ASSOCIATION_REVIEW',
              ].includes(w.phase || '')
            "
            text
            @click="open('extend', w)"
            >申请一次延期</el-button
          >
        </div>
      </article>
    </section>
    <section
      v-if="['cases', 'association-cases'].includes(kind)"
      class="panel section-gap"
    >
      <h2>说明与证据</h2>
      <template v-if="ownWindow('EVIDENCE')"
        ><el-input
          v-model="statement"
          type="textarea"
          :rows="4"
          maxlength="10000"
          show-word-limit
          placeholder="请客观填写本人陈述；每次提交均会保留历史"
        /><el-button
          class="section-gap"
          type="primary"
          :loading="busy"
          @click="sendStatement"
          >提交本人陈述</el-button
        ></template
      >
      <p v-else class="muted">
        陈述提交窗口尚未启动、已结束，或当前账号不是提交方。请查看成功通知和个人截止时间。
      </p>
      <article v-for="s in record.statements" :key="s.id" class="record-row">
        <div>
          <strong
            >{{ person(s.submitterId) }} · {{ date(s.submittedAt) }}</strong
          >
          <p class="pre-wrap">{{ s.content }}</p>
        </div>
      </article>
      <el-form
        v-if="participant"
        label-position="top"
        class="section-gap"
        @submit.prevent="upload"
        ><el-checkbox v-model="forReview"
          >补充用于申诉或新证据复审的材料</el-checkbox
        >
        <el-form-item
          v-if="forReview"
          label="实际发现或取得新证据的时间"
          required
          ><el-date-picker v-model="discoveredAt" type="datetime"
        /></el-form-item>
        <el-form-item label="材料说明与来源" required
          ><el-input
            v-model="uploadDescription"
            type="textarea"
            maxlength="10000"
        /></el-form-item>
        <el-form-item label="选择材料（PNG、JPEG或PDF，最多10MiB）"
          ><input
            type="file"
            accept="image/png,image/jpeg,application/pdf"
            @change="chooseFile" /></el-form-item
        ><el-button native-type="submit" :loading="busy" :disabled="!file"
          >上传私人材料</el-button
        >
      </el-form>
      <ChatEvidence
        v-if="kind === 'cases' && participant"
        :id="id"
        @done="load"
      />
      <article v-for="e in record.evidences" :key="e.id" class="record-row">
        <div>
          <strong>{{ e.originalFilename || "用户陈述" }}</strong>
          <p>{{ e.description }}</p>
          <p class="muted">
            {{ person(e.submitterId) }} · {{ date(e.submittedAt) }}
          </p>
        </div>
        <div>
          <ChatRecords
            v-if="e.sourceType === 'PLATFORM_RECORD'"
            :evidence="e.id"
          /><StateTag :value="e.status" /><el-button
            text
            @click="download(e.id)"
            >下载查看</el-button
          ><el-button
            v-if="caseHandler && e.status === 'SUBMITTED'"
            text
            @click="open('evidence-review', e)"
            >核验材料</el-button
          >
        </div>
      </article>
    </section>
    <section v-if="kind === 'cases'" class="panel section-gap">
      <template v-if="admin">
        <h2>案件负责人</h2>
        <p>
          {{
            record.assignedAuditorId
              ? person(record.assignedAuditorId)
              : "尚未领取"
          }}
          · 版本 {{ record.assignmentVersion }}
        </p>
        <el-button :disabled="busy" @click="open('assignment')">{{
          record.assignedAuditorId === auth.user?.id ? "转交案件" : "领取案件"
        }}</el-button>
        <article
          v-for="entry in record.assignmentHistory"
          :key="entry.id"
          class="record-row"
        >
          <p>
            {{ entry.actionType === "CASE_CLAIMED" ? "领取" : "转交" }} ·
            {{ date(entry.createdAt) }} · {{ entry.summary }}
          </p>
        </article>
      </template>
      <h2>预约处理与责任认定</h2>
      <p>
        维持或终止预约，与判断任何一方责任是两项独立决定。管理员须记录双方联系情况并核验材料。
      </p>
      <div v-if="caseHandler" class="button-row">
        <el-button @click="open('contact')">记录实际联系情况</el-button
        ><el-button @click="open('resolution')">处理预约或延期</el-button
        ><el-button @click="open('decision')">分别记录责任决定</el-button>
      </div>
      <template v-if="record.handoverEvents?.length">
        <h3>交接记录与复核</h3>
        <article
          v-for="event in record.handoverEvents"
          :key="event.id"
          class="record-row"
        >
          <div>
            <p>
              {{ handoverLabels[event.eventType || ""] }} ·
              {{ date(event.recordedAt) }} · {{ person(event.actorId)
              }}{{ event.outcome ? " · " + handoverLabels[event.outcome] : "" }}
            </p>
            <p v-if="event.notes" class="pre-wrap">{{ event.notes }}</p>
          </div>
          <el-button
            v-if="
              caseHandler &&
              event.eventType === 'NO_SHOW' &&
              !record.handoverEvents?.some(
                (review) => review.reportId === event.id,
              )
            "
            @click="open('handover-review', event)"
            >复核未到场说明</el-button
          >
        </article>
      </template>
      <article v-for="c in record.contacts" :key="c.id" class="record-row">
        <p>
          {{ person(c.partyUserId) }} · {{ c.method }} · {{ c.outcome }} ·
          {{ c.note }}
        </p>
      </article>
      <article v-for="r in record.resolutions" :key="r.id" class="record-row">
        <div>
          <strong>{{ outcomeNames[r.outcome || ""] }}</strong>
          <p>{{ r.reason }}</p>
          <p class="muted">{{ date(r.decidedAt) }}</p>
        </div>
      </article>
      <article v-for="d in record.decisions" :key="d.id" class="record-row">
        <div>
          <h3>
            {{ person(d.subjectUserId) }}：{{
              outcomeNames[d.responsibilityResult || ""]
            }}
          </h3>
          <p class="pre-wrap">{{ d.decisionText }}</p>
          <p class="pre-wrap">依据：{{ d.basis }}</p>
          <p class="muted">{{ date(d.decidedAt) }}</p>
        </div>
        <div>
          <el-button v-if="canAppeal(d)" text @click="open('appeal', d)"
            >在期限内提出申诉</el-button
          ><el-button
            v-if="admin && d.responsibilityResult === 'VIOLATION'"
            text
            @click="open('penalty', d)"
            >依据该决定提出处罚</el-button
          >
        </div>
      </article>
    </section>
    <section v-if="kind === 'association-cases'" class="panel section-gap">
      <h2>人工审查决定</h2>
      <p>
        手机号或邮箱相关历史材料需人工核验；不能仅凭IP或设备判断。初始48小时，最多延长一次48小时，临时限制到期不会自动延续。
      </p>
      <el-button
        v-if="admin && record.status === 'INVESTIGATING'"
        @click="open('association-decision')"
        >记录人工审查结果</el-button
      ><el-button
        v-if="
          auth.user?.id === record.suspectedUserId &&
          record.status === 'CONFIRMED' &&
          ownWindow('APPEAL_WINDOW')
        "
        @click="open('association-appeal')"
        >提出账号关联申诉</el-button
      >
      <article v-for="a in record.appeals" :key="a.id" class="record-row">
        <RouterLink :to="'/governance/association-appeals/' + a.id"
          >{{ a.appealNo }} · {{ a.reason }}</RouterLink
        ><StateTag :value="a.status" />
      </article>
    </section>
    <section
      v-if="kind === 'appeals' || kind === 'association-appeals' || reviewKind"
      class="panel section-gap"
    >
      <h2>申诉与复审进度</h2>
      <p class="small-note">
        审核及受理期限按中国大陆法定节假日和调休日历计算。新证据应在发现或取得后30天内申请复审；双方拥有独立回应机会。
      </p>
      <div class="button-row">
        <el-button
          v-if="
            admin && ['SUBMITTED', 'UNDER_REVIEW'].includes(record.status || '')
          "
          @click="open('review')"
          >处理申诉</el-button
        ><el-button
          v-if="admin && reviewKind && record.status === 'PENDING'"
          @click="open('accept-review')"
          >受理或驳回复审申请</el-button
        ><el-button
          v-if="admin && reviewKind && record.status === 'IN_PROGRESS'"
          @click="open('review')"
          >作出复审结论</el-button
        ><el-button
          v-if="
            !reviewKind &&
            ownAppeal &&
            ['ACCEPTED', 'REJECTED'].includes(record.status || '')
          "
          @click="open('new-evidence')"
          >申请新证据复审</el-button
        >
      </div>
      <template
        v-if="
          reviewKind &&
          (ownWindow('COUNTERPARTY_REPLY') || ownWindow('APPLICANT_REPLY'))
        "
        ><el-input
          class="section-gap"
          v-model="statement"
          type="textarea"
          :rows="4"
          maxlength="9000"
          placeholder="对新证据及对方意见作出回应"
        /><el-button class="section-gap" :loading="busy" @click="reply"
          >提交本人回应</el-button
        ></template
      >
      <article v-for="o in record.outcomes" :key="o.id" class="record-row">
        <div>
          <h3>{{ outcomeNames[o.outcome || ""] }}</h3>
          <p class="pre-wrap">{{ o.reason }}</p>
          <p>{{ date(o.createdAt) }}</p>
        </div>
      </article>
      <article
        v-for="r in record.reexaminations"
        :key="r.id"
        class="record-row"
      >
        <RouterLink
          :to="
            '/governance/' +
            (association ? 'association-reexaminations' : 'reexaminations') +
            '/' +
            r.id
          "
          >第{{ r.reexaminationRound }}轮新证据复审</RouterLink
        ><StateTag :value="r.status" />
      </article>
    </section>
    <section v-if="kind === 'punishments'" class="panel section-gap">
      <h2>复核与暂停</h2>
      <div class="button-row">
        <el-button
          v-if="
            admin &&
            record.status === 'PENDING_APPROVAL' &&
            record.createdBy !== auth.user?.id
          "
          @click="open('permanent-approval')"
          >独立复核永久限制</el-button
        ><el-button
          v-if="
            admin &&
            record.status === 'ACTIVE' &&
            ['LISTING', 'TRADING', 'COMMUNICATION'].includes(
              record.scopeCode || '',
            )
          "
          @click="open('pause-request')"
          >申请暂时解除该项功能限制</el-button
        >
      </div>
      <p class="small-note">
        暂停需要另一名独立管理员批准；账户整体保护不会被单项功能暂停解除。结束后恢复原处罚仍有效的范围。
      </p>
      <article v-for="p in record.suspensions" :key="p.id" class="record-row">
        <div>
          <p>{{ p.requestReason || p.reason }}</p>
          <StateTag :value="p.status" />
        </div>
        <el-button
          v-if="
            admin &&
            p.status === 'PENDING' &&
            p.requestedBy !== auth.user?.id &&
            p.punishmentDeciderId !== auth.user?.id
          "
          @click="open('pause-review', p)"
          >独立审批暂停</el-button
        >
      </article>
      <article v-for="a in record.actions" :key="a.id" class="record-row">
        <p>
          {{ penaltyActions[a.actionType || ""] || "处理记录" }} ·
          {{ a.reason }} · {{ date(a.createdAt) }}
        </p>
      </article>
    </section>
    <section v-if="record.notices?.length" class="panel section-gap">
      <h2>通知状态</h2>
      <article v-for="n in record.notices" :key="n.id" class="record-row">
        <div>
          <p>
            {{ person(n.recipientId) }} ·
            {{ noticeNames[n.notificationType || ""] || "平台进展通知" }}
          </p>
          <p class="muted">成功发送：{{ date(n.sentAt) }}</p>
        </div>
        <StateTag :value="n.deliveryStatus" />
      </article>
    </section>
    <section v-if="admin && record.tasks?.length" class="panel section-gap">
      <h2>通知任务处理记录</h2>
      <article v-for="t in record.tasks" :key="t.id" class="record-row">
        <div>
          <p>尝试{{ t.attemptCount }} / {{ t.maxAttempts }}次</p>
          <p>{{ t.lastError || "暂无错误记录" }}</p>
        </div>
        <StateTag :value="t.status" />
      </article>
    </section>
  </template>
  <el-dialog v-model="dialog" title="填写处理信息" width="min(660px,94vw)"
    ><el-form label-position="top" @submit.prevent="submit">
      <el-form-item
        v-if="
          action === 'assignment' && record?.assignedAuditorId === auth.user?.id
        "
        label="转交给"
        required
      >
        <el-select v-model="assigneeId" placeholder="选择另一位管理员">
          <el-option
            v-for="candidate in assignees"
            :key="candidate.id"
            :label="candidate.displayName || candidate.id"
            :value="candidate.id"
          />
        </el-select>
      </el-form-item>
      <el-form-item v-if="action === 'handover-review'" label="复核意见">
        <el-select v-model="form.outcome">
          <el-option label="有材料支持" value="SUPPORTED" />
          <el-option label="材料不支持" value="NOT_SUPPORTED" />
          <el-option label="材料不足" value="INSUFFICIENT" />
        </el-select>
      </el-form-item>
      <el-form-item
        v-if="action === 'contact'"
        label="实际联系的当事人"
        required
        ><el-select v-model="form.partyUserId"
          ><el-option
            v-for="p in record?.parties"
            :key="p.id"
            :label="p.displayName"
            :value="p.id" /></el-select
      ></el-form-item>
      <template v-if="action === 'contact'"
        ><el-form-item label="联系渠道"
          ><el-select v-model="form.method"
            ><el-option label="站内沟通" value="IN_APP" /><el-option
              label="本人实际电话联系"
              value="PHONE" /><el-option
              label="本人实际邮件联系"
              value="EMAIL" /><el-option
              label="其他已发生的联系"
              value="OTHER" /></el-select></el-form-item
        ><el-form-item label="实际结果"
          ><el-select v-model="form.contactOutcome"
            ><el-option label="已联系并回应" value="REACHED" /><el-option
              label="已尝试，尚未回复"
              value="NO_RESPONSE" /><el-option
              label="未能联系上"
              value="UNREACHABLE" /></el-select></el-form-item
        ><el-form-item label="实际联系时间"
          ><el-date-picker
            v-model="form.contactedAt"
            type="datetime" /></el-form-item
      ></template>
      <el-form-item
        v-if="action === 'resolution' || action === 'review'"
        label="处理结果"
        ><el-select v-model="form.outcome"
          ><template v-if="action === 'resolution'"
            ><el-option label="维持预约" value="MAINTAIN" /><el-option
              label="终止预约（不自动认责）"
              value="TERMINATE" /><el-option
              label="延期一次48小时"
              value="EXTEND" /></template
          ><template v-else
            ><el-option label="维持原决定" value="UPHOLD" /><el-option
              label="修改原决定"
              value="MODIFY" /><el-option
              label="撤销原决定"
              value="REVOKE" /></template></el-select
      ></el-form-item>
      <el-form-item v-if="action === 'decision'" label="本条责任决定针对谁"
        ><el-select v-model="form.subjectUserId"
          ><el-option
            v-for="p in record?.parties"
            :key="p.id"
            :label="p.displayName"
            :value="p.id" /></el-select
      ></el-form-item>
      <el-form-item
        v-if="
          action === 'decision' ||
          (action === 'review' && form.outcome === 'MODIFY' && !association)
        "
        label="责任认定"
        ><el-select v-model="form.result"
          ><el-option label="未发现违规" value="NO_VIOLATION" /><el-option
            label="存在违规（须已核验证据）"
            value="VIOLATION" /><el-option
            label="证据不足"
            value="INSUFFICIENT_EVIDENCE" /></el-select
      ></el-form-item>
      <el-form-item
        v-if="
          [
            'accept-review',
            'permanent-approval',
            'pause-review',
            'association-decision',
          ].includes(action)
        "
        label="审核结论"
        ><el-radio-group v-model="form.approve"
          ><el-radio :value="true">{{
            action === "association-decision"
              ? "材料支持关联认定"
              : "同意 / 通过"
          }}</el-radio
          ><el-radio :value="false">{{
            action === "association-decision" ? "关联不成立" : "驳回 / 不通过"
          }}</el-radio></el-radio-group
        ></el-form-item
      >
      <el-form-item v-if="action === 'evidence-review'" label="材料核验结果"
        ><el-radio-group v-model="form.status"
          ><el-radio value="ACCEPTED">采纳</el-radio
          ><el-radio value="REJECTED">不采纳</el-radio></el-radio-group
        ></el-form-item
      >
      <el-form-item
        v-if="action === 'extend'"
        :label="
          selected?.phase &&
          ['APPEAL_REVIEW', 'REEXAM_ACCEPT', 'REEXAM_REVIEW'].includes(
            selected.phase,
          )
            ? '延长工作日（最多5个）'
            : '延长小时（最多48小时）'
        "
        ><el-input-number
          v-model="form.amount"
          :min="1"
          :max="
            selected?.phase &&
            ['APPEAL_REVIEW', 'REEXAM_ACCEPT', 'REEXAM_REVIEW'].includes(
              selected.phase,
            )
              ? 5
              : 48
          "
      /></el-form-item>
      <template v-if="action === 'penalty'"
        ><el-form-item label="处罚类型"
          ><el-select v-model="form.punishmentType"
            ><el-option
              label="临时功能限制"
              value="FEATURE_RESTRICTION" /><el-option
              label="临时账户限制"
              value="TEMPORARY_SUSPENSION" /><el-option
              label="永久限制（须第二管理员复核）"
              value="PERMANENT_BAN" /></el-select></el-form-item
        ><el-form-item label="生效时间"
          ><el-date-picker
            v-model="form.startAt"
            type="datetime" /></el-form-item
        ><el-form-item
          v-if="form.punishmentType !== 'PERMANENT_BAN'"
          label="结束时间"
          ><el-date-picker v-model="form.endAt" type="datetime" /></el-form-item
      ></template>
      <el-form-item
        v-if="action === 'penalty' || action === 'pause-request'"
        label="限制范围"
        ><el-select v-model="form.scope"
          ><el-option
            v-for="(label, key) in scopeNames"
            :key="key"
            :label="label"
            :value="key" /></el-select
      ></el-form-item>
      <el-form-item
        v-if="action === 'pause-review' && form.approve"
        label="批准暂停小时（最多48小时）"
        ><el-input-number v-model="form.hours" :min="1" :max="48"
      /></el-form-item>
      <template v-if="action === 'new-evidence'"
        ><p>可先返回原案件上传新取得的材料；旧证据不能重复冒充新证据。</p>
        <el-form-item label="重要新证据摘要" required
          ><el-input
            v-model="form.summary"
            type="textarea"
            maxlength="10000" /></el-form-item
        ><el-form-item label="实际发现或取得时间" required
          ><el-date-picker
            v-model="form.discoveredAt"
            type="datetime" /></el-form-item
        ><el-form-item label="发现经过与来源说明" required
          ><el-input
            v-model="form.discoveryExplanation"
            type="textarea"
            maxlength="2000" /></el-form-item
        ><el-form-item label="选择本人已上传的新材料" required
          ><el-select v-model="form.evidenceIds" multiple
            ><el-option
              v-for="e in evidenceChoices"
              :key="e.id"
              :label="e.originalFilename + ' · ' + date(e.submittedAt)"
              :value="e.id" /></el-select></el-form-item
      ></template>
      <el-form-item label="具体理由、事实或处理说明" required
        ><el-input
          v-model="form.reason"
          type="textarea"
          :rows="4"
          :maxlength="
            action === 'review' && association
              ? 4000
              : [
                    'resolution',
                    'decision',
                    'review',
                    'new-evidence',
                    'pause-request',
                  ].includes(action)
                ? 10000
                : action === 'contact' || action === 'extend'
                  ? 2000
                  : 1000
          "
          show-word-limit
      /></el-form-item>
      <el-form-item
        v-if="action === 'decision' || action === 'review'"
        label="证据与判断依据"
        required
        ><el-input
          v-model="form.basis"
          type="textarea"
          :rows="3"
          :maxlength="association ? 4000 : 10000"
      /></el-form-item>
      <el-button native-type="submit" type="primary" :loading="busy"
        >核对后提交</el-button
      >
    </el-form></el-dialog
  >
</template>
<style scoped>
.record-row {
  display: flex;
  justify-content: space-between;
  gap: 20px;
  padding: 18px 0;
  border-bottom: 1px solid #e5e9e6;
}
.record-row > div {
  min-width: 0;
}
.pre-wrap {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
.el-select {
  width: 100%;
}
.record-row p {
  overflow-wrap: anywhere;
}
@media (max-width: 600px) {
  .record-row {
    flex-direction: column;
  }
}
</style>
