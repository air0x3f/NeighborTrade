<script setup lang="ts">
import { computed, watch, ref } from "vue";
import { RouterLink } from "vue-router";
import { lookup, people } from "../core/identities";
import { portrait } from "../core/community";
const props = defineProps<{
  id: string;
  fallback?: string;
  large?: boolean;
  only?: boolean;
}>();
watch(
  () => props.id,
  (id) => lookup(id),
  { immediate: true },
);
const person = computed(() => people[props.id]),
  name = computed(() => person.value?.displayName || props.fallback || "用户");
const url = computed(() =>
  person.value?.avatarId
    ? portrait(props.id, person.value.avatarId, !props.large)
    : "",
);
const broken = ref("");
</script>
<template>
  <component
    :is="only ? 'span' : RouterLink"
    :to="only ? undefined : '/people/' + id"
    class="nt-person"
    :aria-label="name"
  >
    <span class="nt-face" :class="{ big: large }"
      ><img
        v-if="url && broken !== url"
        :src="url"
        alt=""
        @error="broken = url"
      /><template v-else>{{ Array.from(name)[0] }}</template></span
    >
    <span v-if="!only">{{ name }}</span></component
  >
</template>
