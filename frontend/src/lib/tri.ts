/** Tri d'un tableau selon une, deux ou trois colonnes (la première prime, les suivantes départagent les égalités). */
export interface CritereTri<K extends string> {
  cle: K | "";
  decroissant: boolean;
}

export function trier<T, K extends keyof T & string>(lignes: T[], criteres: CritereTri<K>[]): T[] {
  const actifs = criteres.filter((c): c is CritereTri<K> & { cle: K } => c.cle !== "");
  if (actifs.length === 0) return lignes;
  return [...lignes].sort((a, b) => {
    for (const { cle, decroissant } of actifs) {
      const x = a[cle];
      const y = b[cle];
      const delta =
        typeof x === "number" && typeof y === "number"
          ? x - y
          : String(x).localeCompare(String(y), "fr", { sensitivity: "base", numeric: true });
      if (delta !== 0) return decroissant ? -delta : delta;
    }
    return 0;
  });
}
