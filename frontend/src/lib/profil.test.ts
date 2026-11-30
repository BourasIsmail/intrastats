import { describe, expect, it } from "vitest";
import { traduire, type Translate } from "./i18n/core";
import { ar } from "./i18n/ar";
import { emailValide, verifierMotDePasse } from "./profil";

const tFr: Translate = (cle, params) => traduire("fr", cle, params);
const tAr: Translate = (cle, params) => traduire("ar", cle, params);
const ok = { ancien: "ancien-mdp", nouveau: "Nouveau-mdp-2026", confirmation: "Nouveau-mdp-2026" };

describe("verifierMotDePasse", () => {
  it("accepte un mot de passe valide", () => {
    expect(verifierMotDePasse(ok, tFr)).toBeNull();
  });
  it("exige les trois champs", () => {
    expect(verifierMotDePasse({ ...ok, confirmation: "" }, tFr)).toContain("trois champs");
  });
  it("exige 10 caractères minimum", () => {
    expect(verifierMotDePasse({ ...ok, nouveau: "123456789", confirmation: "123456789" }, tFr)).toContain("10 caractères");
    expect(verifierMotDePasse({ ...ok, nouveau: "1234567890", confirmation: "1234567890" }, tFr)).toBeNull();
  });
  it("refuse un nouveau mot de passe identique à l'ancien", () => {
    expect(verifierMotDePasse({ ancien: "Meme-mdp-2026", nouveau: "Meme-mdp-2026", confirmation: "Meme-mdp-2026" }, tFr)).toContain("différent");
  });
  it("refuse une confirmation différente", () => {
    expect(verifierMotDePasse({ ...ok, confirmation: "Autre-mdp-2026" }, tFr)).toContain("confirmation");
  });
  it("donne les mêmes erreurs en arabe", () => {
    expect(verifierMotDePasse({ ...ok, confirmation: "Autre-mdp-2026" }, tAr)).toBe(ar["profil.erreurMdpConfirmation"]);
  });
});

describe("emailValide", () => {
  it("accepte vide ou bien formé, refuse le reste", () => {
    expect(emailValide("")).toBe(true);
    expect(emailValide("agent@exemple.ma")).toBe(true);
    expect(emailValide("agent@exemple")).toBe(false);
    expect(emailValide("pas un email")).toBe(false);
  });
});
