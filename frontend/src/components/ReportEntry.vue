<script setup lang="ts">
import { ref } from "vue";
import { ElMessageBox, ElMessage } from "element-plus";
import { task } from "../core/operations";
import { auth } from "../core/auth";
const props = defineProps<{ kind: string; target: string }>();
const { run, command, error, busy, current } = task();
const done = ref("");
function submit() {
  const target = props.target;
  void run(async () => {
    const { value } = await ElMessageBox.prompt(
      "只描述公开页面可见的问题，请勿填写联系方式和私人材料。",
      "举报" + (props.kind === "USER" ? "用户" : "商品"),
      {
        inputType: "textarea",
        inputValidator: (v) =>
          (!!v?.trim() && v.length <= 500) || "请填写 1 至 500 字",
        confirmButtonText: "提交举报",
        cancelButtonText: "返回",
      },
    );
    if (!current() || target !== props.target) return;
    done.value = await command({
      action: "REPORT",
      kind: props.kind,
      id: target,
      reason: value,
    });
    ElMessage.success("举报已提交，回执编号 " + done.value);
  });
}
</script>
<template>
  <div v-if="auth.user">
    <el-button link type="danger" :loading="busy" @click="submit"
      >举报{{ kind === "USER" ? "用户" : "商品" }}</el-button
    >
    <RouterLink v-if="done" to="/my/reports">查看回执</RouterLink
    ><span role="alert">{{ error }}</span>
  </div>
</template>
