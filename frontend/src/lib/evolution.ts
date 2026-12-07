import type { EvolutionSerie } from "./types";

export interface PointMensuel {
  annee: number;
  mois: number;
  masculins: number | null;
  feminins: number | null;
  total: number | null;
}

const cle = (annee: number, mois: number) => annee * 12 + (mois - 1);

/**
 * Courbe mensuelle continue d'un centre : somme des activités retenues, un point par mois entre le premier
 * et le dernier mois saisis. Un mois sans aucune saisie reste à null (la courbe est interrompue, pas ramenée à 0).
 */
export function agreger(series: EvolutionSerie[], activiteId: number | null): PointMensuel[] {
  const parMois = new Map<number, { m: number | null; f: number | null }>();
  for (const s of series) {
    if (activiteId !== null && s.activiteId !== activiteId) continue;
    for (const p of s.points) {
      const k = cle(p.annee, p.mois);
      const cur = parMois.get(k) ?? { m: null, f: null };
      if (p.masculins !== null) cur.m = (cur.m ?? 0) + p.masculins;
      if (p.feminins !== null) cur.f = (cur.f ?? 0) + p.feminins;
      parMois.set(k, cur);
    }
  }
  if (parMois.size === 0) return [];
  const cles = [...parMois.keys()];
  const debut = Math.min(...cles);
  const fin = Math.max(...cles);
  const out: PointMensuel[] = [];
  for (let k = debut; k <= fin; k++) {
    const v = parMois.get(k);
    const m = v?.m ?? null;
    const f = v?.f ?? null;
    out.push({
      annee: Math.floor(k / 12),
      mois: (k % 12) + 1,
      masculins: m,
      feminins: f,
      total: m === null && f === null ? null : (m ?? 0) + (f ?? 0),
    });
  }
  return out;
}

/** Garde les n derniers mois (n = 0 : tout). */
export function derniersMois(points: PointMensuel[], n: number): PointMensuel[] {
  return n > 0 && points.length > n ? points.slice(points.length - n) : points;
}

/** Dernier mois saisi et variation en % par rapport au mois saisi précédent (null si non calculable). */
export function resume(points: PointMensuel[]): { dernier: PointMensuel; variation: number | null } | null {
  const saisis = points.filter((p) => p.total !== null);
  if (saisis.length === 0) return null;
  const dernier = saisis[saisis.length - 1];
  const avant = saisis.length > 1 ? saisis[saisis.length - 2] : null;
  const variation = avant && avant.total ? ((dernier.total! - avant.total) / avant.total) * 100 : null;
  return { dernier, variation };
}

/** Graduations « rondes » de 0 au maximum, environ n intervalles. */
export function graduations(max: number, n = 4): number[] {
  if (max <= 0) return [0, 1];
  const brut = max / n;
  const mag = Math.pow(10, Math.floor(Math.log10(brut)));
  const pas = [1, 2, 5, 10].map((x) => x * mag).find((x) => x >= brut) ?? 10 * mag;
  const out: number[] = [];
  for (let v = 0; v <= max + pas - 1e-9; v += pas) {
    out.push(Math.round(v * 1e6) / 1e6);
    if (v >= max) break;
  }
  return out;
}
