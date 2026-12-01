package ma.entraide.intranet.statistique;

import java.util.List;

/**
 * Les sept indicateurs saisis pour une activité de centre et une période. Le total des bénéficiaires est calculé
 * (masculins + féminins) et n'est pas saisi. Un indicateur est null tant qu'il n'a pas été saisi.
 * (La colonne historique « alphabetisation » reste en base mais n'est plus saisie ni affichée.)
 */
public record Valeurs(Integer masculins, Integer feminins,
                      Integer agentsTitulaires, Integer agentsVacataires, Integer agentsVolontaires,
                      Integer agentsAssociations, Integer agentsAutreDep) {

    public static final List<String> CLES = List.of("masculins", "feminins",
            "agentsTitulaires", "agentsVacataires", "agentsVolontaires", "agentsAssociations", "agentsAutreDep");

    public static final List<String> LIBELLES = List.of("Masculins", "Féminins",
            "Agents titulaires", "Agents vacataires", "Agents volontaires", "Agents des associations",
            "Agents autre département");

    public static Valeurs vide() {
        return new Valeurs(null, null, null, null, null, null, null);
    }

    public static Valeurs of(Statistique s) {
        if (s == null) {
            return vide();
        }
        return new Valeurs(s.getMasculins(), s.getFeminins(), s.getAgentsTitulaires(),
                s.getAgentsVacataires(), s.getAgentsVolontaires(), s.getAgentsAssociations(), s.getAgentsAutreDep());
    }

    /** Total des bénéficiaires : null tant qu'aucun des deux effectifs n'est saisi. */
    public Integer totalBeneficiaires() {
        if (masculins == null && feminins == null) {
            return null;
        }
        return (masculins == null ? 0 : masculins) + (feminins == null ? 0 : feminins);
    }

    /** Valeurs dans l'ordre de {@link #CLES}. */
    public List<Integer> asList() {
        return java.util.Arrays.asList(masculins, feminins, agentsTitulaires, agentsVacataires,
                agentsVolontaires, agentsAssociations, agentsAutreDep);
    }

    public void applyTo(Statistique s) {
        s.setMasculins(masculins);
        s.setFeminins(feminins);
        s.setAgentsTitulaires(agentsTitulaires);
        s.setAgentsVacataires(agentsVacataires);
        s.setAgentsVolontaires(agentsVolontaires);
        s.setAgentsAssociations(agentsAssociations);
        s.setAgentsAutreDep(agentsAutreDep);
    }
}
