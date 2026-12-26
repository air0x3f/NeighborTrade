import { onMounted, onUnmounted, ref } from "vue";

export function useClock() {
  const now = ref(Date.now());
  let timer: number | undefined;
  const refresh = () => {
    now.value = Date.now();
  };
  onMounted(() => {
    timer = window.setInterval(refresh, 1000);
    document.addEventListener("visibilitychange", refresh);
  });
  onUnmounted(() => {
    window.clearInterval(timer);
    document.removeEventListener("visibilitychange", refresh);
  });
  return now;
}
