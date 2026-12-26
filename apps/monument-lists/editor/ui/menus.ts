// A Codex menu keeps its highlight through typing, and Enter would take that entry over what is
// typed. Codex 2.9.0 gives its ComboBox no way to drop it but its menu's own
// `handleMenuItemChange`, which is not part of its public interface: see to it at each upgrade.
import { useTemplateRef } from 'vue'

export function useUnhighlight(name: string): () => void {
  const combobox = useTemplateRef(name)
  return () => {
    const { menu } = combobox.value as unknown as {
      menu?: { handleMenuItemChange(change: 'highlighted', item: null): void }
    }
    menu?.handleMenuItemChange('highlighted', null)
  }
}
