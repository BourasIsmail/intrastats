"use client";

import { useRouter } from "next/navigation";
import { useEffect, useState, type FormEvent } from "react";
import { api, post, put } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { useTerritoire } from "@/lib/hooks";
import { useI18n } from "@/lib/i18n";
import { LOCALES } from "@/lib/i18n/core";
import { emailValide, verifierMotDePasse } from "@/lib/profil";
import { Info } from "@/components/Info";
import { Modal } from "@/components/Modal";
import type { Profil } from "@/lib/types";

type Dialogue = "infos" | "mdp" | null;

/** Page « Mon profil » : chaque utilisateur modifie son nom, son e-mail et son mot de passe (jamais son rôle ni son périmètre). */
export default function ProfilPage() {
  const router = useRouter();
  const { refresh } = useAuth();
  const { regions, provinces } = useTerritoire();
  const { t, lang, nom: nomAffiche, erreur: messageErreur } = useI18n();
  const [profil, setProfil] = useState<Profil | null>(null);
  const [message, setMessage] = useState<{ ton: "ok" | "bad"; texte: string } | null>(null);
  const [dialogue, setDialogue] = useState<Dialogue>(null);
  const [erreurForm, setErreurForm] = useState<string | null>(null);
  const [envoi, setEnvoi] = useState(false);
  // informations
  const [nom, setNom] = useState("");
  const [email, setEmail] = useState("");
  // mot de passe
  const [ancien, setAncien] = useState("");
  const [nouveau, setNouveau] = useState("");
  const [confirmation, setConfirmation] = useState("");

  useEffect(() => {
    api<Profil>("/api/auth/profil")
      .then((p) => {
        setProfil(p);
        // Mot de passe temporaire : on ouvre directement la fenêtre de changement.
        if (p.motDePasseTemporaire) setDialogue("mdp");
      })
      .catch((e) => setMessage({ ton: "bad", texte: messageErreur(e) }));
  }, [messageErreur]);

  function ouvrirInfos() {
    if (!profil) return;
    setNom(profil.nom);
    setEmail(profil.email ?? "");
    setErreurForm(null);
    setMessage(null);
    setDialogue("infos");
  }

  function ouvrirMdp() {
    setAncien(""); setNouveau(""); setConfirmation("");
    setErreurForm(null);
    setMessage(null);
    setDialogue("mdp");
  }

  async function enregistrerInfos(e: FormEvent) {
    e.preventDefault();
    if (!nom.trim()) return setErreurForm(t("profil.erreurNom"));
    if (!emailValide(email)) return setErreurForm(t("profil.erreurEmail"));
    setEnvoi(true);
    setErreurForm(null);
    try {
      setProfil(await put<Profil>("/api/auth/profil", { nom: nom.trim(), email: email.trim() || null }));
      await refresh();
      setDialogue(null);
      setMessage({ ton: "ok", texte: t("profil.msgEnregistre") });
    } catch (err) {
      setErreurForm(messageErreur(err));
    } finally {
      setEnvoi(false);
    }
  }

  async function changerMdp(e: FormEvent) {
    e.preventDefault();
    const erreur = verifierMotDePasse({ ancien, nouveau, confirmation }, t);
    if (erreur) return setErreurForm(erreur);
    setEnvoi(true);
    setErreurForm(null);
    try {
      await post("/api/auth/mot-de-passe", { ancien, nouveau });
      const etaitTemporaire = profil?.motDePasseTemporaire;
      await refresh();
      setDialogue(null);
      setAncien(""); setNouveau(""); setConfirmation("");
      if (etaitTemporaire) {
        router.replace("/");
      } else {
        setProfil(await api<Profil>("/api/auth/profil"));
        setMessage({ ton: "ok", texte: t("profil.msgMdp") });
      }
    } catch (err) {
      setErreurForm(messageErreur(err));
    } finally {
      setEnvoi(false);
    }
  }

  const perimetre = () => {
    if (!profil) return null;
    if (profil.role === "ADMIN") return t("users.toutesRegions");
    if (profil.role === "REGIONAL") {
      const r = regions.find((x) => x.id === profil.regionId);
      return r && nomAffiche(r.nomFr, r.nomAr);
    }
    const p = provinces.find((x) => x.id === profil.provinceId);
    return p && nomAffiche(p.nomFr, p.nomAr);
  };

  // L'heure du serveur est en UTC (sans fuseau dans la réponse).
  const derniere = profil?.derniereConnexion
    ? new Date(`${profil.derniereConnexion}Z`).toLocaleString(LOCALES[lang], { dateStyle: "medium", timeStyle: "short" })
    : null;

  return (
    <>
      <div className="page-head">
        <h1>{t("profil.titre")}</h1>
      </div>

      {profil?.motDePasseTemporaire && <div className="banner warn" role="status">{t("profil.mdpTemporaire")}</div>}
      {message && <div className={`banner ${message.ton}`} role="status" aria-live="polite">{message.texte}</div>}

      {profil && (
        <>
          <section className="card form-section">
            <div className="row" style={{ justifyContent: "space-between", flexWrap: "wrap" }}>
              <h2>{t("profil.infos")}</h2>
              <button className="btn" type="button" onClick={ouvrirInfos}>{t("profil.modifier")}</button>
            </div>
            <dl className="infos">
              <Info label={t("profil.nom")}>{profil.nom}</Info>
              <Info label={t("profil.email")}>{profil.email && <span dir="ltr">{profil.email}</span>}</Info>
            </dl>
          </section>

          <section className="card form-section">
            <h2>{t("profil.compte")}</h2>
            <dl className="infos">
              <Info label={t("profil.login")}><span dir="ltr">{profil.login}</span></Info>
              <Info label={t("profil.matricule")}>{profil.matricule && <span dir="ltr">{profil.matricule}</span>}</Info>
              <Info label={t("profil.role")}>{t(`role.${profil.role}`)}</Info>
              <Info label={t("profil.perimetre")}>{perimetre()}</Info>
              <Info label={t("profil.derniereConnexion")}>{derniere}</Info>
            </dl>
          </section>

          <section className="card form-section">
            <div className="row" style={{ justifyContent: "space-between", flexWrap: "wrap" }}>
              <div>
                <h2>{t("profil.motDePasse")}</h2>
                <div className="muted" style={{ marginTop: 4 }} aria-hidden="true">••••••••••</div>
              </div>
              <button className="btn" type="button" onClick={ouvrirMdp}>{t("profil.changerMdp")}</button>
            </div>
          </section>
        </>
      )}

      {dialogue === "infos" && (
        <Modal titre={t("profil.titreModif")} onClose={() => setDialogue(null)}>
          <form onSubmit={enregistrerInfos} noValidate style={{ display: "flex", flexDirection: "column", gap: 14 }}>
            <div className="field">
              <label htmlFor="pf-nom">{t("profil.nom")}</label>
              <input id="pf-nom" className="input" value={nom} maxLength={120} autoComplete="name" onChange={(e) => setNom(e.target.value)} />
            </div>
            <div className="field">
              <label htmlFor="pf-email">{t("profil.email")}</label>
              <input id="pf-email" className="input" type="email" dir="ltr" value={email} maxLength={160} autoComplete="email" onChange={(e) => setEmail(e.target.value)} />
            </div>
            {erreurForm && <div className="banner bad" role="alert">{erreurForm}</div>}
            <div className="actions">
              <button className="btn primary" type="submit" disabled={envoi}>{t("action.enregistrer")}</button>
              <button className="btn" type="button" onClick={() => setDialogue(null)}>{t("action.annuler")}</button>
            </div>
          </form>
        </Modal>
      )}

      {dialogue === "mdp" && (
        <Modal titre={t("profil.titreMdp")} onClose={() => { if (!profil?.motDePasseTemporaire) setDialogue(null); }}>
          <form onSubmit={changerMdp} noValidate style={{ display: "flex", flexDirection: "column", gap: 14 }}>
            <div className="field">
              <label htmlFor="pm-ancien">{t("profil.mdpActuel")}</label>
              <input id="pm-ancien" className="input" type="password" dir="ltr" autoComplete="current-password" value={ancien} onChange={(e) => setAncien(e.target.value)} />
            </div>
            <div className="field">
              <label htmlFor="pm-nouveau">{t("profil.mdpNouveau")}</label>
              <input id="pm-nouveau" className="input" type="password" dir="ltr" autoComplete="new-password" value={nouveau} onChange={(e) => setNouveau(e.target.value)} />
            </div>
            <div className="field">
              <label htmlFor="pm-confirmation">{t("profil.mdpConfirmation")}</label>
              <input id="pm-confirmation" className="input" type="password" dir="ltr" autoComplete="new-password" value={confirmation} onChange={(e) => setConfirmation(e.target.value)} />
            </div>
            {erreurForm && <div className="banner bad" role="alert">{erreurForm}</div>}
            <div className="actions">
              <button className="btn primary" type="submit" disabled={envoi}>{t("action.enregistrer")}</button>
              {!profil?.motDePasseTemporaire && <button className="btn" type="button" onClick={() => setDialogue(null)}>{t("action.annuler")}</button>}
            </div>
          </form>
        </Modal>
      )}
    </>
  );
}
