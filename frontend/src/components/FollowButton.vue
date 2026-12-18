<script setup lang="ts">
import { useRouter, useRoute } from "vue-router";
import { ElMessage } from "element-plus";
import { auth, hasRole } from "../core/auth";
import { api, getSessionVersion } from "../core/api";
import { people, pending, changed, lookup } from "../core/identities";
import { root, followLabel, type Relation } from "../core/community";
import { errorText } from "../core/display";
const props = defineProps<{ id: string }>(),
  route = useRoute(),
  router = useRouter();
async function toggle() {
  const id = props.id,
    item = people[id];
  if (!auth.user)
    return router.push({ path: "/login", query: { next: route.fullPath } });
  if (!item || pending.has(id)) return;
  pending.add(id);
  const session = getSessionVersion();
  try {
    const relation = await api<Relation>(
      root + "/following/" + id,
      item.relation.following ? "DELETE" : "PUT",
    );
    if (session !== getSessionVersion()) return;
    item.relation = relation;
    changed();
    ElMessage.success(
      relation.following ? "已关注，可在我的关注开启上新提醒" : "已取消关注",
    );
  } catch (e) {
    if (session === getSessionVersion()) {
      ElMessage.error(errorText(e));
      lookup(id);
    }
  } finally {
    if (session === getSessionVersion()) pending.delete(id);
  }
}
</script>
<template>
  <el-button
    v-if="auth.user?.id !== id && (!auth.user || hasRole('USER')) && people[id]"
    :type="people[id].relation.following ? 'default' : 'primary'"
    round
    :loading="pending.has(id)"
    @click="toggle"
    >{{ followLabel(people[id].relation) }}</el-button
  >
</template>
