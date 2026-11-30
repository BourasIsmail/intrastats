import type { Translate } from "./i18n/core";

export const MDP_MIN = 10;

export const emailValide = (v: string): boolean => v.trim() === "" || /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(v.trim());

/** Mêmes règles que le serveur (le serveur fait foi) ; renvoie le message d'erreur ou null. */
export function verifierMotDePasse(v: { ancien: string; nouveau: string; confirmation: string }, t: Translate): string | null {
  if (!v.ancien || !v.nouveau || !v.confirmation) return t("profil.erreurMdpChamps");
  if (v.nouveau.length < MDP_MIN) return t("profil.erreurMdpCourt");
  if (v.nouveau === v.ancien) return t("profil.erreurMdpIdentique");
  if (v.nouveau !== v.confirmation) return t("profil.erreurMdpConfirmation");
  return null;
}
