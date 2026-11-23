<script setup lang="ts">
import { statuses } from "../core/display";
defineProps<{ value?: string | null }>();
</script>
<template>
  <span class="state-tag" :class="'state-' + value">{{
    statuses[value || ""] || value || "—"
  }}</span>
</template>
