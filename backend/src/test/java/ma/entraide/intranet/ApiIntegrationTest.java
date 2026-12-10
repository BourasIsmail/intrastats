package ma.entraide.intranet;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Parcours complets sur base H2 (mode MySQL) avec les données d'exemple.
 * Chaque test est annulé à la fin (@Transactional).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ApiIntegrationTest {

    private static final long OCTOBRE = 2;
    private static final long SALE = 2;
    private static final long KENITRA = 3;

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired jakarta.persistence.EntityManager em;

    // ------------------------------------------------------------ outils

    private Cookie login(String login, String password) throws Exception {
        MvcResult r = mvc.perform(post("/api/auth/login").header("X-Requested-With", "test")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"login\":\"" + login + "\",\"motDePasse\":\"" + password + "\"}"))
                .andExpect(status().isOk()).andReturn();
        Cookie c = r.getResponse().getCookie("access_token");
        assertThat(c).isNotNull();
        assertThat(c.isHttpOnly()).isTrue();
        return c;
    }

    private MockHttpServletRequestBuilder with(MockHttpServletRequestBuilder b, Cookie c) {
        return b.cookie(c).header("X-Requested-With", "test");
    }

    private JsonNode body(MvcResult r) throws Exception {
        return json.readTree(r.getResponse().getContentAsString());
    }

    private JsonNode saisie(Cookie c, long province) throws Exception {
        return body(mvc.perform(with(get("/api/statistiques?periodeId=" + OCTOBRE + "&provinceId=" + province), c))
                .andExpect(status().isOk()).andReturn());
    }

    private String ligne(long centreActiviteId, int m, int f, String etat, String motif) {
        return "{\"centreActiviteId\":" + centreActiviteId + ",\"valeurs\":{\"masculins\":" + m + ",\"feminins\":" + f
                + ",\"agentsTitulaires\":1,\"agentsVacataires\":0,"
                + "\"agentsVolontaires\":1,\"agentsAssociations\":0,\"agentsAutreDep\":0},\"etat\":\"" + etat
                + "\",\"motif\":" + (motif == null ? "null" : "\"" + motif + "\"") + "}";
    }

    /** Remplit correctement les 5 activités de Salé (ids 2 à 6). */
    private String saisieComplete() {
        return "{\"lignes\":[" + ligne(2, 20, 78, "ACTIF", null) + "," + ligne(3, 14, 11, "ACTIF", null) + ","
                + ligne(4, 22, 19, "ACTIF", null) + ","
                + ligne(5, 0, 0, "FERME_TEMPORAIREMENT", "Travaux de réfection") + ","
                + ligne(6, 18, 45, "ACTIF", null) + "]}";
    }

    // ------------------------------------------------------------ authentification

    @Test
    void protectedEndpointsRequireAuthentication() throws Exception {
        mvc.perform(get("/api/periodes")).andExpect(status().isUnauthorized());
    }

    @Test
    void wrongPasswordIsRejected() throws Exception {
        mvc.perform(post("/api/auth/login").header("X-Requested-With", "test")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"login\":\"admin\",\"motDePasse\":\"mauvais\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void legacyMysqlPasswordIsUpgradedToBcryptOnFirstLogin() throws Exception {
        String before = jdbc.queryForObject("SELECT mot_de_passe FROM utilisateur WHERE login = 'admin'", String.class);
        assertThat(before).startsWith("{mysql}");

        login("admin", "admin2026");
        em.flush();   // le test est transactionnel : on force l'écriture avant de relire en SQL

        String after = jdbc.queryForObject("SELECT mot_de_passe FROM utilisateur WHERE login = 'admin'", String.class);
        assertThat(after).startsWith("{bcrypt}");
        // le même mot de passe fonctionne toujours avec le nouveau hash
        login("admin", "admin2026");
    }

    @Test
    void loginIsBlockedAfterTooManyFailures() throws Exception {
        // Identifiant dédié : le compteur est en mémoire et partagé entre les tests, il ne doit pas bloquer les autres.
        for (int i = 0; i < 5; i++) {
            mvc.perform(post("/api/auth/login").header("X-Requested-With", "test")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"login\":\"cible.bloquee\",\"motDePasse\":\"x" + i + "\"}")).andExpect(status().isUnauthorized());
        }
        mvc.perform(post("/api/auth/login").header("X-Requested-With", "test")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"login\":\"cible.bloquee\",\"motDePasse\":\"x\"}"))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void mutatingRequestWithoutCustomHeaderIsRefused() throws Exception {
        Cookie admin = login("admin", "admin2026");
        mvc.perform(post("/api/periodes").cookie(admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mois\":11,\"annee\":2026}"))
                .andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------ périodes

    @Test
    void severalPeriodsCanBeOpenAtTheSameTimeAndOnlyAdminManagesPeriods() throws Exception {
        Cookie admin = login("admin", "admin2026");
        Cookie prov = login("prov.sale", "prov2026");

        // octobre est ouverte : on peut en ouvrir une autre (novembre) sans clôturer la première
        JsonNode novembre = body(mvc.perform(with(post("/api/periodes"), admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"mois\":11,\"annee\":2026}")).andExpect(status().isOk()).andReturn());
        long novembreId = novembre.get("id").asLong();
        em.flush();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM periode WHERE statut = 'OUVERTE'", Integer.class)).isEqualTo(2);
        // la même période ne peut pas être créée deux fois
        mvc.perform(with(post("/api/periodes"), admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"mois\":11,\"annee\":2026}")).andExpect(status().isConflict());

        // le provincial saisit dans chacune des deux périodes ouvertes
        for (long periode : new long[]{OCTOBRE, novembreId}) {
            mvc.perform(with(put("/api/statistiques/lignes?periodeId=" + periode + "&provinceId=" + SALE), prov)
                    .contentType(MediaType.APPLICATION_JSON).content(saisieComplete())).andExpect(status().isOk());
        }

        // un provincial ne gère pas les périodes
        mvc.perform(with(post("/api/periodes/" + OCTOBRE + "/cloturer"), prov)).andExpect(status().isForbidden());
        mvc.perform(with(post("/api/periodes/" + OCTOBRE + "/cloturer"), admin)).andExpect(status().isOk());
        // octobre clôturée : verrouillée ; novembre reste ouverte
        mvc.perform(with(put("/api/statistiques/lignes?periodeId=" + OCTOBRE + "&provinceId=" + SALE), prov)
                .contentType(MediaType.APPLICATION_JSON).content(saisieComplete())).andExpect(status().isConflict());
        mvc.perform(with(put("/api/statistiques/lignes?periodeId=" + novembreId + "&provinceId=" + SALE), prov)
                .contentType(MediaType.APPLICATION_JSON).content(saisieComplete())).andExpect(status().isOk());
        // l'admin peut rouvrir octobre alors que novembre est encore ouverte
        mvc.perform(with(post("/api/periodes/" + OCTOBRE + "/rouvrir"), admin)).andExpect(status().isOk());
        em.flush();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM periode WHERE statut = 'OUVERTE'", Integer.class)).isEqualTo(2);
        mvc.perform(with(post("/api/periodes/" + OCTOBRE + "/rouvrir"), admin)).andExpect(status().isConflict());   // déjà ouverte
    }

    // ------------------------------------------------------------ périmètre

    @Test
    void dashboardSummaryCountsActivitiesLeftToEnterAndBeneficiaries() throws Exception {
        Cookie prov = login("prov.sale", "prov2026");
        String url = "/api/tableau-de-bord/synthese?periodeId=" + OCTOBRE;

        JsonNode avant = body(mvc.perform(with(get(url), prov)).andExpect(status().isOk()).andReturn());
        assertThat(avant.at("/cartes/activitesActives").asInt()).isEqualTo(5);
        assertThat(avant.at("/cartes/activitesASaisir").asInt()).isEqualTo(5);
        assertThat(avant.at("/provinces")).hasSize(1);                       // périmètre : Salé seulement
        assertThat(avant.at("/provinces/0/province").asText()).isEqualTo("Salé");
        assertThat(avant.at("/provinces/0/region").asText()).isNotBlank();

        mvc.perform(with(put("/api/statistiques/lignes?periodeId=" + OCTOBRE + "&provinceId=" + SALE), prov)
                .contentType(MediaType.APPLICATION_JSON).content(saisieComplete())).andExpect(status().isOk());

        JsonNode apres = body(mvc.perform(with(get(url), prov)).andExpect(status().isOk()).andReturn());
        assertThat(apres.at("/cartes/activitesASaisir").asInt()).isZero();
        assertThat(apres.at("/cartes/masculins").asLong()).isEqualTo(20 + 14 + 22 + 0 + 18);
        assertThat(apres.at("/cartes/feminins").asLong()).isEqualTo(78 + 11 + 19 + 0 + 45);
        assertThat(apres.at("/cartes/beneficiaires").asLong()).isEqualTo(227);
        assertThat(apres.at("/total").asLong()).isEqualTo(227);

        // Les groupes (axes) et leurs catégories totalisent exactement les cartes.
        long sommeGroupes = 0;
        for (JsonNode g : apres.get("groupes")) {
            long sommeLignes = 0;
            for (JsonNode l : g.get("lignes")) {
                assertThat(l.get("total").asLong()).isEqualTo(l.get("masculins").asLong() + l.get("feminins").asLong());
                sommeLignes += l.get("total").asLong();
            }
            assertThat(g.get("total").asLong()).isEqualTo(sommeLignes);
            sommeGroupes += g.get("total").asLong();
        }
        assertThat(sommeGroupes).isEqualTo(227);
    }

    @Test
    void dashboardSummaryRequiresAuthentication() throws Exception {
        mvc.perform(get("/api/tableau-de-bord/synthese?periodeId=" + OCTOBRE)).andExpect(status().isUnauthorized());
    }

    @Test
    void centreListShowsRegionAndActiveActivityCount() throws Exception {
        Cookie prov = login("prov.sale", "prov2026");
        JsonNode page = body(mvc.perform(with(get("/api/centres?size=100"), prov)).andExpect(status().isOk()).andReturn());
        assertThat(page.get("content").size()).isGreaterThan(0);
        for (JsonNode c : page.get("content")) {
            assertThat(c.get("regionNom").asText()).isNotBlank();
            assertThat(c.get("nbActivitesActives").asInt()).isLessThanOrEqualTo(c.get("nbActivites").asInt());
        }
    }

    @Test
    void centreEvolutionListsMonthlyBeneficiariesPerActivityAndRespectsScope() throws Exception {
        Cookie prov = login("prov.sale", "prov2026");
        Cookie admin = login("admin", "admin2026");

        // Le centre 2 (Salé) a des chiffres dans les données d'exemple.
        jdbc.update("UPDATE periode SET comptee_en_stats = TRUE");
        JsonNode evo = body(mvc.perform(with(get("/api/centres/2/evolution"), prov)).andExpect(status().isOk()).andReturn());
        assertThat(evo.get("centreId").asLong()).isEqualTo(2);
        assertThat(evo.get("series").size()).isGreaterThan(0);
        for (JsonNode serie : evo.get("series")) {
            assertThat(serie.get("activite").asText()).isNotBlank();
            int dernier = -1;
            for (JsonNode p : serie.get("points")) {
                int cle = p.get("annee").asInt() * 12 + p.get("mois").asInt();
                assertThat(cle).isGreaterThan(dernier);                        // ordre chronologique, un point par mois
                dernier = cle;
                assertThat(p.get("masculins").asLong()).isGreaterThanOrEqualTo(0);
            }
        }

        // Une période non comptée dans les statistiques disparaît des courbes.
        int avant = evo.get("series").get(0).get("points").size();
        long periode = jdbc.queryForObject("SELECT periode_id FROM statistique s JOIN centre_activite ca ON ca.id = s.centre_activite_id "
                + "WHERE ca.centre_id = 2 AND s.masculins IS NOT NULL LIMIT 1", Long.class);
        jdbc.update("UPDATE periode SET comptee_en_stats = FALSE WHERE id = ?", periode);
        JsonNode apres = body(mvc.perform(with(get("/api/centres/2/evolution"), admin)).andExpect(status().isOk()).andReturn());
        int total = 0, totalAvant = 0;
        for (JsonNode s : evo.get("series")) totalAvant += s.get("points").size();
        for (JsonNode s : apres.get("series")) total += s.get("points").size();
        assertThat(total).isLessThan(totalAvant);
        assertThat(avant).isGreaterThan(0);

        // Hors périmètre : un provincial ne voit pas un centre d'une autre province ; sans connexion : 401.
        long autre = jdbc.queryForObject("SELECT id FROM centre WHERE province_id <> " + SALE + " LIMIT 1", Long.class);
        mvc.perform(with(get("/api/centres/" + autre + "/evolution"), prov)).andExpect(status().isForbidden());
        mvc.perform(get("/api/centres/2/evolution")).andExpect(status().isUnauthorized());
        mvc.perform(with(get("/api/centres/999999/evolution"), admin)).andExpect(status().isNotFound());
    }

    @Test
    void provincialSeesOnlyOwnProvince() throws Exception {
        Cookie prov = login("prov.sale", "prov2026");
        mvc.perform(with(get("/api/statistiques?periodeId=" + OCTOBRE + "&provinceId=" + KENITRA), prov))
                .andExpect(status().isForbidden());
        JsonNode provinces = body(mvc.perform(with(get("/api/provinces"), prov)).andExpect(status().isOk()).andReturn());
        assertThat(provinces).hasSize(1);
        assertThat(provinces.get(0).get("nomFr").asText()).isEqualTo("Salé");
    }

    @Test
    void regionalSeesProvincesOfOwnRegionInReadOnly() throws Exception {
        Cookie reg = login("reg.rsk", "reg2026");
        JsonNode provinces = body(mvc.perform(with(get("/api/provinces"), reg)).andExpect(status().isOk()).andReturn());
        assertThat(provinces).hasSize(3);               // Rabat, Salé, Kénitra ; pas Fès

        JsonNode s = saisie(reg, SALE);
        assertThat(s.get("modifiable").asBoolean()).isFalse();
        mvc.perform(with(get("/api/statistiques?periodeId=" + OCTOBRE + "&provinceId=4"), reg))
                .andExpect(status().isForbidden());      // Fès : autre région
        mvc.perform(with(put("/api/statistiques/lignes?periodeId=" + OCTOBRE + "&provinceId=" + SALE), reg)
                .contentType(MediaType.APPLICATION_JSON).content(saisieComplete())).andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------ saisie

    @Test
    void tableListsOneRowPerActivityWithPreviousMonthValues() throws Exception {
        Cookie prov = login("prov.sale", "prov2026");
        JsonNode s = saisie(prov, SALE);
        assertThat(s.get("statut").asText()).isEqualTo("NON_COMMENCEE");
        assertThat(s.get("modifiable").asBoolean()).isTrue();
        JsonNode lignes = s.get("lignes");
        assertThat(lignes).hasSize(5);
        // Centre Bouknadel · Alphabétisation : septembre = 21 masculins, 40 féminins
        JsonNode bouknadel = null;
        for (JsonNode l : lignes) {
            if (l.get("centreNom").asText().equals("Centre Bouknadel")) {
                bouknadel = l;
            }
        }
        assertThat(bouknadel).isNotNull();
        assertThat(bouknadel.get("precedentes").get("masculins").asInt()).isEqualTo(21);
        assertThat(bouknadel.get("precedentes").get("feminins").asInt()).isEqualTo(40);
    }

    @Test
    void fullWorkflowDraftSubmitValidateAndLock() throws Exception {
        Cookie prov = login("prov.sale", "prov2026");
        Cookie admin = login("admin", "admin2026");

        // 1. brouillon incomplet : enregistré, mais refusé à la soumission
        mvc.perform(with(put("/api/statistiques/lignes?periodeId=" + OCTOBRE + "&provinceId=" + SALE), prov)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"lignes\":[" + ligne(2, 20, 78, "ACTIF", null) + "]}")).andExpect(status().isOk());
        assertThat(saisie(prov, SALE).get("statut").asText()).isEqualTo("BROUILLON");
        MvcResult refused = mvc.perform(with(post("/api/statistiques/soumettre?periodeId=" + OCTOBRE + "&provinceId=" + SALE), prov))
                .andExpect(status().isUnprocessableEntity()).andReturn();
        assertThat(body(refused).get("details").size()).isGreaterThan(0);

        // 2. saisie complète puis soumission
        mvc.perform(with(put("/api/statistiques/lignes?periodeId=" + OCTOBRE + "&provinceId=" + SALE), prov)
                .contentType(MediaType.APPLICATION_JSON).content(saisieComplete())).andExpect(status().isOk());
        JsonNode soumis = body(mvc.perform(with(post("/api/statistiques/soumettre?periodeId=" + OCTOBRE + "&provinceId=" + SALE), prov))
                .andExpect(status().isOk()).andReturn());
        assertThat(soumis.get("statut").asText()).isEqualTo("SOUMIS");
        assertThat(soumis.get("modifiable").asBoolean()).isFalse();

        // 3. soumise : plus modifiable, mais le provincial peut la reprendre
        mvc.perform(with(put("/api/statistiques/lignes?periodeId=" + OCTOBRE + "&provinceId=" + SALE), prov)
                .contentType(MediaType.APPLICATION_JSON).content(saisieComplete())).andExpect(status().isConflict());
        mvc.perform(with(post("/api/statistiques/brouillon?periodeId=" + OCTOBRE + "&provinceId=" + SALE), prov))
                .andExpect(status().isOk());
        mvc.perform(with(post("/api/statistiques/soumettre?periodeId=" + OCTOBRE + "&provinceId=" + SALE), prov))
                .andExpect(status().isOk());

        // 4. l'admin vérifie : le provincial ne peut pas valider ; l'admin détecte les écarts
        mvc.perform(with(post("/api/statistiques/valider?periodeId=" + OCTOBRE + "&provinceId=" + SALE), prov))
                .andExpect(status().isForbidden());
        JsonNode vue = saisie(admin, SALE);
        boolean ecartTrouve = false;
        for (JsonNode l : vue.get("lignes")) {
            if (l.get("activiteNom").asText().equals("Alphabétisation") && l.get("centreNom").asText().equals("Centre Tabriquet")) {
                ecartTrouve = l.get("ecarts").toString().contains("feminins");
            }
        }
        assertThat(ecartTrouve).as("féminins 30 -> 78 doit être signalé").isTrue();

        JsonNode valide = body(mvc.perform(with(post("/api/statistiques/valider?periodeId=" + OCTOBRE + "&provinceId=" + SALE), admin))
                .andExpect(status().isOk()).andReturn());
        assertThat(valide.get("statut").asText()).isEqualTo("VALIDE");

        // 5. validée : verrouillée
        mvc.perform(with(post("/api/statistiques/brouillon?periodeId=" + OCTOBRE + "&provinceId=" + SALE), prov))
                .andExpect(status().isConflict());
        Integer audits = jdbc.queryForObject("SELECT COUNT(*) FROM journal_audit WHERE action = 'SAISIE_VALIDEE'", Integer.class);
        assertThat(audits).isEqualTo(1);
    }

    @Test
    void returnedSubmissionMustBeCorrectedAndResubmitted() throws Exception {
        Cookie prov = login("prov.sale", "prov2026");
        Cookie admin = login("admin", "admin2026");
        mvc.perform(with(put("/api/statistiques/lignes?periodeId=" + OCTOBRE + "&provinceId=" + SALE), prov)
                .contentType(MediaType.APPLICATION_JSON).content(saisieComplete())).andExpect(status().isOk());
        mvc.perform(with(post("/api/statistiques/soumettre?periodeId=" + OCTOBRE + "&provinceId=" + SALE), prov))
                .andExpect(status().isOk());

        // renvoi sans motif : refusé
        mvc.perform(with(post("/api/statistiques/renvoyer?periodeId=" + OCTOBRE + "&provinceId=" + SALE), admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"motif\":\"\"}")).andExpect(status().isUnprocessableEntity());
        mvc.perform(with(post("/api/statistiques/renvoyer?periodeId=" + OCTOBRE + "&provinceId=" + SALE), admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"motif\":\"Vérifier les féminins de Tabriquet\"}"))
                .andExpect(status().isOk());

        JsonNode s = saisie(prov, SALE);
        assertThat(s.get("statut").asText()).isEqualTo("A_CORRIGER");
        assertThat(s.get("motifRenvoi").asText()).contains("Tabriquet");
        assertThat(s.get("modifiable").asBoolean()).isTrue();
        mvc.perform(with(post("/api/statistiques/soumettre?periodeId=" + OCTOBRE + "&provinceId=" + SALE), prov))
                .andExpect(status().isOk());
    }

    @Test
    void invalidValuesAreRejectedEvenAsDraft() throws Exception {
        Cookie prov = login("prov.sale", "prov2026");
        mvc.perform(with(put("/api/statistiques/lignes?periodeId=" + OCTOBRE + "&provinceId=" + SALE), prov)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"lignes\":[" + ligne(2, -5, 10, "ACTIF", null) + "]}")).andExpect(status().isUnprocessableEntity());
    }

    @Test
    void cannotWriteToAnActivityOfAnotherProvince() throws Exception {
        Cookie prov = login("prov.sale", "prov2026");
        // activité 7 = Centre Maamora (Kénitra)
        mvc.perform(with(put("/api/statistiques/lignes?periodeId=" + OCTOBRE + "&provinceId=" + SALE), prov)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"lignes\":[" + ligne(7, 1, 1, "ACTIF", null) + "]}")).andExpect(status().isUnprocessableEntity());
        // et pas dans une autre province non plus
        mvc.perform(with(put("/api/statistiques/lignes?periodeId=" + OCTOBRE + "&provinceId=" + KENITRA), prov)
                .contentType(MediaType.APPLICATION_JSON).content(saisieComplete())).andExpect(status().isForbidden());
    }

    @Test
    void closedPeriodLocksEntry() throws Exception {
        Cookie prov = login("prov.sale", "prov2026");
        Cookie admin = login("admin", "admin2026");
        mvc.perform(with(post("/api/periodes/" + OCTOBRE + "/cloturer"), admin)).andExpect(status().isOk());
        mvc.perform(with(put("/api/statistiques/lignes?periodeId=" + OCTOBRE + "&provinceId=" + SALE), prov)
                .contentType(MediaType.APPLICATION_JSON).content(saisieComplete())).andExpect(status().isConflict());
        assertThat(saisie(prov, SALE).get("modifiable").asBoolean()).isFalse();
    }

    // ------------------------------------------------------------ listes, export, centres, comptes

    @Test
    void dashboardAndVerificationQueueReflectStatuses() throws Exception {
        Cookie prov = login("prov.sale", "prov2026");
        Cookie admin = login("admin", "admin2026");
        mvc.perform(with(put("/api/statistiques/lignes?periodeId=" + OCTOBRE + "&provinceId=" + SALE), prov)
                .contentType(MediaType.APPLICATION_JSON).content(saisieComplete())).andExpect(status().isOk());
        mvc.perform(with(post("/api/statistiques/soumettre?periodeId=" + OCTOBRE + "&provinceId=" + SALE), prov))
                .andExpect(status().isOk());

        JsonNode d = body(mvc.perform(with(get("/api/tableau-de-bord?periodeId=" + OCTOBRE), admin))
                .andExpect(status().isOk()).andReturn());
        assertThat(d.get("provinces").asInt()).isEqualTo(4);
        assertThat(d.get("soumises").asInt()).isEqualTo(1);
        assertThat(d.get("nonCommencees").asInt()).isEqualTo(3);

        JsonNode file = body(mvc.perform(with(get("/api/saisies?periodeId=" + OCTOBRE + "&statut=SOUMIS"), admin))
                .andExpect(status().isOk()).andReturn());
        assertThat(file).hasSize(1);
        assertThat(file.get(0).get("provinceNom").asText()).isEqualTo("Salé");
    }

    @Test
    void excelExportRespectsScope() throws Exception {
        Cookie prov = login("prov.sale", "prov2026");
        MvcResult ok = mvc.perform(with(get("/api/statistiques/export.xlsx?periodeId=" + OCTOBRE), prov))
                .andExpect(status().isOk()).andReturn();
        assertThat(ok.getResponse().getContentAsByteArray()).startsWith('P', 'K');   // fichier zip (xlsx)
        mvc.perform(with(get("/api/statistiques/export.xlsx?periodeId=" + OCTOBRE + "&provinceId=" + KENITRA), prov))
                .andExpect(status().isForbidden());
    }

    @Test
    void pdfExportContainsTheTableAndRespectsScope() throws Exception {
        Cookie prov = login("prov.sale", "prov2026");
        MvcResult ok = mvc.perform(with(get("/api/statistiques/export.pdf?periodeId=" + OCTOBRE), prov))
                .andExpect(status().isOk()).andReturn();
        byte[] data = ok.getResponse().getContentAsByteArray();
        assertThat(new String(data, 0, 5, java.nio.charset.StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        com.lowagie.text.pdf.PdfReader reader = new com.lowagie.text.pdf.PdfReader(data);
        assertThat(reader.getNumberOfPages()).isEqualTo(1);               // une seule province dans le périmètre
        String texte = new com.lowagie.text.pdf.parser.PdfTextExtractor(reader).getTextFromPage(1);
        assertThat(texte).contains("Salé").contains("Centre Bouknadel").contains("Total province");
        assertThat(texte).doesNotContain("Kénitra");
        assertThat(texte).doesNotContainPattern("[\\u0600-\\u06FF]");   // plus de nom arabe de centre

        mvc.perform(with(get("/api/statistiques/export.pdf?periodeId=" + OCTOBRE + "&provinceId=" + KENITRA), prov))
                .andExpect(status().isForbidden());

        // l'admin obtient une section par province (4 provinces d'exemple)
        Cookie admin = login("admin", "admin2026");
        byte[] tout = mvc.perform(with(get("/api/statistiques/export.pdf?periodeId=" + OCTOBRE), admin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertThat(new com.lowagie.text.pdf.PdfReader(tout).getNumberOfPages()).isGreaterThanOrEqualTo(4);
        // le régional exporte sa région seulement (pas Fès)
        Cookie reg = login("reg.rsk", "reg2026");
        byte[] region = mvc.perform(with(get("/api/statistiques/export.pdf?periodeId=" + OCTOBRE), reg))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        com.lowagie.text.pdf.PdfReader r = new com.lowagie.text.pdf.PdfReader(region);
        assertThat(r.getNumberOfPages()).isEqualTo(3);
    }

    @Test
    void closedActivityStaysVisibleInPeriodsWhereItHasFigures() throws Exception {
        Cookie admin = login("admin", "admin2026");
        Cookie prov = login("prov.sale", "prov2026");
        // Couture et broderie (centre Hay Salam, activité 5) cesse le 1er août 2026 : elle a pourtant des chiffres en septembre.
        jdbc.update("UPDATE centre_activite SET date_cessation = DATE '2026-08-01' WHERE id = 5");
        JsonNode sept = body(mvc.perform(with(get("/api/statistiques?periodeId=1&provinceId=" + SALE), admin))
                .andExpect(status().isOk()).andReturn());
        assertThat(sept.get("lignes")).hasSize(5);           // septembre : 5 lignes malgré la cessation
        JsonNode oct = saisie(prov, SALE);
        assertThat(oct.get("lignes")).hasSize(4);            // octobre : plus de chiffres, plus de ligne
    }

    @Test
    void centreFormCarriesLandRegistryAndEquipment() throws Exception {
        Cookie prov = login("prov.sale", "prov2026");
        String form = "{\"code\":\"SL-200\",\"nomFr\":\"Centre complet\",\"nomAr\":\"مركز كامل\",\"communeId\":2,"
                + "\"latitude\":34.05,\"longitude\":-6.8,\"positionExacte\":true,"
                + "\"foncier\":{\"propriete\":\"Location\",\"loyerMensuel\":2500.00,\"numeroContrat\":\"C-1\",\"dateContrat\":\"2024-01-15\"},"
                + "\"equipement\":{\"eau\":true,\"electricite\":true,\"assainissement\":false,\"telephone\":false,"
                + "\"internet\":true,\"nbOrdinateurs\":8,\"nbImprimantes\":2}}";
        JsonNode cree = body(mvc.perform(with(post("/api/centres"), prov).contentType(MediaType.APPLICATION_JSON).content(form))
                .andExpect(status().isOk()).andReturn());
        assertThat(cree.get("foncier").get("loyerMensuel").decimalValue()).isEqualByComparingTo("2500");
        assertThat(cree.get("equipement").get("nbOrdinateurs").asInt()).isEqualTo(8);
        assertThat(cree.get("nomAr").asText()).isEqualTo("مركز كامل");

        long id = cree.get("id").asLong();
        String modif = form.replace("\"nbOrdinateurs\":8", "\"nbOrdinateurs\":12");
        JsonNode maj = body(mvc.perform(with(put("/api/centres/" + id), prov).contentType(MediaType.APPLICATION_JSON).content(modif))
                .andExpect(status().isOk()).andReturn());
        assertThat(maj.get("equipement").get("nbOrdinateurs").asInt()).isEqualTo(12);

        // un nombre négatif est refusé
        mvc.perform(with(put("/api/centres/" + id), prov).contentType(MediaType.APPLICATION_JSON)
                .content(form.replace("\"nbOrdinateurs\":8", "\"nbOrdinateurs\":-1"))).andExpect(status().isUnprocessableEntity());

        // ouvrir puis cesser une activité du catalogue
        JsonNode avecActivite = body(mvc.perform(with(post("/api/centres/" + id + "/activites"), prov)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"activiteId\":1,\"capacite\":30}"))
                .andExpect(status().isOk()).andReturn());
        assertThat(avecActivite.get("activites")).hasSize(1);
        long caId = avecActivite.get("activites").get(0).get("id").asLong();
        JsonNode cessee = body(mvc.perform(with(post("/api/centres/" + id + "/activites/" + caId + "/cesser"), prov)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"date\":\"2026-10-31\",\"motif\":\"Fin de convention\"}"))
                .andExpect(status().isOk()).andReturn());
        assertThat(cessee.get("activites").get(0).get("dateCessation").asText()).isEqualTo("2026-10-31");
    }

    @Test
    void provincialManagesCentresOnlyInOwnProvince() throws Exception {
        Cookie prov = login("prov.sale", "prov2026");
        JsonNode liste = body(mvc.perform(with(get("/api/centres"), prov)).andExpect(status().isOk()).andReturn());
        assertThat(liste.get("total").asInt()).isEqualTo(3);

        String form = "{\"code\":\"SL-100\",\"nomFr\":\"Centre Test\",\"type\":\"Centre simple\",\"provinceId\":" + KENITRA + "}";
        JsonNode cree = body(mvc.perform(with(post("/api/centres"), prov).contentType(MediaType.APPLICATION_JSON).content(form))
                .andExpect(status().isOk()).andReturn());
        // le provincial ne peut pas choisir une autre province : le centre est créé à Salé
        assertThat(cree.get("provinceId").asLong()).isEqualTo(SALE);
        mvc.perform(with(post("/api/centres"), prov).contentType(MediaType.APPLICATION_JSON).content(form))
                .andExpect(status().isConflict());                                    // code déjà utilisé

        Cookie reg = login("reg.rsk", "reg2026");
        mvc.perform(with(post("/api/centres"), reg).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"X-1\",\"nomFr\":\"X\",\"provinceId\":" + SALE + "}")).andExpect(status().isForbidden());
    }

    @Test
    void centreCodeIsOptional() throws Exception {
        Cookie prov = login("prov.sale", "prov2026");
        // Sans code, ou avec un code vide : accepté, plusieurs centres sans code peuvent coexister.
        for (String form : new String[] {
                "{\"nomFr\":\"Sans code A\",\"provinceId\":" + SALE + "}",
                "{\"code\":\"  \",\"nomFr\":\"Sans code B\",\"provinceId\":" + SALE + "}"}) {
            JsonNode cree = body(mvc.perform(with(post("/api/centres"), prov).contentType(MediaType.APPLICATION_JSON).content(form))
                    .andExpect(status().isOk()).andReturn());
            assertThat(cree.get("code").isNull()).isTrue();
        }
        // Le nom reste obligatoire.
        mvc.perform(with(post("/api/centres"), prov).contentType(MediaType.APPLICATION_JSON).content("{\"provinceId\":" + SALE + "}"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void onlyAdminManagesUsers() throws Exception {
        Cookie admin = login("admin", "admin2026");
        Cookie prov = login("prov.sale", "prov2026");
        mvc.perform(with(get("/api/utilisateurs"), prov)).andExpect(status().isForbidden());

        String form = "{\"nom\":\"Nouveau\",\"login\":\"nouveau.prov\",\"role\":\"PROVINCIAL\",\"provinceId\":" + KENITRA + "}";
        JsonNode created = body(mvc.perform(with(post("/api/utilisateurs"), admin).contentType(MediaType.APPLICATION_JSON).content(form))
                .andExpect(status().isOk()).andReturn());
        String temporaire = created.get("motDePasseTemporaire").asText();
        assertThat(temporaire).hasSize(14);
        // le nouveau compte se connecte avec le mot de passe temporaire
        login("nouveau.prov", temporaire);
        // un compte provincial sans province est refusé
        mvc.perform(with(post("/api/utilisateurs"), admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nom\":\"X\",\"login\":\"x.prov\",\"role\":\"PROVINCIAL\"}")).andExpect(status().isUnprocessableEntity());
    }

    // ------------------------------------------------------------ activités des centres, personnel, catalogue

    private JsonNode json(MvcResult r) throws Exception {
        return body(r);
    }

    @Test
    void activityFormCarriesManagerAreaManagementAndConvention() throws Exception {
        Cookie prov = login("prov.sale", "prov2026");
        // les données d'exemple : activité 2 du centre 2 (responsable, superficie, gestion)
        JsonNode centre = body(mvc.perform(with(get("/api/centres/2"), prov)).andExpect(status().isOk()).andReturn());
        JsonNode alpha = null;
        for (JsonNode a : centre.get("activites")) {
            if (a.get("id").asLong() == 2) alpha = a;
        }
        assertThat(alpha).isNotNull();
        assertThat(alpha.get("responsable").asText()).isEqualTo("Benali Samira");
        assertThat(alpha.get("superficie").asInt()).isEqualTo(45);
        assertThat(alpha.get("gestion").asText()).isEqualTo("ENTRAIDE_NATIONALE");

        // ouverture avec tous les champs du formulaire (centre 4, activité 4 = couture)
        String ok = "{\"activiteId\":4,\"dateOuverture\":\"2026-09-01\",\"capacite\":25,\"responsableId\":2,"
                + "\"superficie\":60,\"gestion\":\"COGESTION\",\"partenaire\":\"Association Al Amal\","
                + "\"dateConvention\":\"2026-08-20\"}";
        JsonNode apres = body(mvc.perform(with(post("/api/centres/4/activites"), prov)
                .contentType(MediaType.APPLICATION_JSON).content(ok)).andExpect(status().isOk()).andReturn());
        JsonNode nouvelle = null;
        for (JsonNode a : apres.get("activites")) {
            if (a.get("activiteId").asLong() == 4) nouvelle = a;
        }
        assertThat(nouvelle).isNotNull();
        assertThat(nouvelle.get("responsable").asText()).isEqualTo("Alaoui Youssef");
        assertThat(nouvelle.get("partenaire").asText()).isEqualTo("Association Al Amal");
        assertThat(nouvelle.get("dateConvention").asText()).isEqualTo("2026-08-20");

        // modification : passage à « autre » exige la précision, et efface le partenaire inutile s'il est vidé
        long caId = nouvelle.get("id").asLong();
        String autreSansPrecision = "{\"gestion\":\"AUTRE\",\"capacite\":25}";
        mvc.perform(with(put("/api/centres/4/activites/" + caId), prov).contentType(MediaType.APPLICATION_JSON)
                .content(autreSansPrecision)).andExpect(status().isUnprocessableEntity());
        JsonNode maj = body(mvc.perform(with(put("/api/centres/4/activites/" + caId), prov)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"gestion\":\"AUTRE\",\"gestionAutre\":\"Commune\",\"capacite\":30}"))
                .andExpect(status().isOk()).andReturn());
        JsonNode modifiee = null;
        for (JsonNode a : maj.get("activites")) {
            if (a.get("id").asLong() == caId) modifiee = a;
        }
        assertThat(modifiee.get("gestionAutre").asText()).isEqualTo("Commune");
        assertThat(modifiee.get("capacite").asInt()).isEqualTo(30);
        assertThat(modifiee.get("partenaire").isNull()).isTrue();
    }

    @Test
    void activityFormRejectsInvalidValues() throws Exception {
        Cookie prov = login("prov.sale", "prov2026");
        // date de convention sans association
        mvc.perform(with(post("/api/centres/4/activites"), prov).contentType(MediaType.APPLICATION_JSON)
                .content("{\"activiteId\":4,\"dateConvention\":\"2026-08-20\"}")).andExpect(status().isUnprocessableEntity());
        // gestion inconnue
        mvc.perform(with(post("/api/centres/4/activites"), prov).contentType(MediaType.APPLICATION_JSON)
                .content("{\"activiteId\":4,\"gestion\":\"PIRATE\"}")).andExpect(status().isUnprocessableEntity());
        // capacité et superficie : zéro refusé (valeurs supérieures à 0)
        mvc.perform(with(post("/api/centres/4/activites"), prov).contentType(MediaType.APPLICATION_JSON)
                .content("{\"activiteId\":4,\"capacite\":0}")).andExpect(status().isUnprocessableEntity());
        mvc.perform(with(post("/api/centres/4/activites"), prov).contentType(MediaType.APPLICATION_JSON)
                .content("{\"activiteId\":4,\"superficie\":0}")).andExpect(status().isUnprocessableEntity());
        // capacité négative
        mvc.perform(with(post("/api/centres/4/activites"), prov).contentType(MediaType.APPLICATION_JSON)
                .content("{\"activiteId\":4,\"capacite\":-3}")).andExpect(status().isUnprocessableEntity());
        // responsable d'une autre province (agent 3 = Kénitra)
        mvc.perform(with(post("/api/centres/4/activites"), prov).contentType(MediaType.APPLICATION_JSON)
                .content("{\"activiteId\":4,\"responsableId\":3}")).andExpect(status().isUnprocessableEntity());
        // activité déjà présente dans le centre
        mvc.perform(with(post("/api/centres/2/activites"), prov).contentType(MediaType.APPLICATION_JSON)
                .content("{\"activiteId\":1}")).andExpect(status().isConflict());
        // centre d'une autre province
        mvc.perform(with(post("/api/centres/5/activites"), prov).contentType(MediaType.APPLICATION_JSON)
                .content("{\"activiteId\":4}")).andExpect(status().isForbidden());
    }

    @Test
    void personnelPageIsReservedToTheAdmin() throws Exception {
        Cookie admin = login("admin", "admin2026");
        Cookie prov = login("prov.sale", "prov2026");
        Cookie reg = login("reg.rsk", "reg2026");
        String agent = "{\"nom\":\"Nouri\",\"prenom\":\"Hind\",\"cin\":\"Z900001\",\"sexe\":\"F\",\"centreId\":2,\"nbEnfants\":1}";

        // le provincial et le régional n'ont plus aucun accès au personnel
        mvc.perform(with(get("/api/personnel"), prov)).andExpect(status().isForbidden());
        mvc.perform(with(get("/api/personnel/1"), prov)).andExpect(status().isForbidden());
        mvc.perform(with(post("/api/personnel"), prov).contentType(MediaType.APPLICATION_JSON).content(agent)).andExpect(status().isForbidden());
        mvc.perform(with(get("/api/personnel"), reg)).andExpect(status().isForbidden());
        // et leurs droits ne contiennent plus le personnel
        JsonNode moi = body(mvc.perform(with(get("/api/auth/me"), prov)).andExpect(status().isOk()).andReturn());
        assertThat(moi.get("droits").toString()).doesNotContain("PERSONNEL");
        assertThat(body(mvc.perform(with(get("/api/auth/me"), admin)).andExpect(status().isOk()).andReturn())
                .get("droits").toString()).contains("PERSONNEL_LIRE").contains("PERSONNEL_GERER");

        // l'admin garde la gestion complète, avec filtres par province et par centre
        JsonNode sale = body(mvc.perform(with(get("/api/personnel?provinceId=" + SALE), admin)).andExpect(status().isOk()).andReturn());
        assertThat(sale.get("total").asInt()).isEqualTo(3);
        JsonNode parCentre = body(mvc.perform(with(get("/api/personnel?centreId=2&actifSeulement=true"), admin))
                .andExpect(status().isOk()).andReturn());
        assertThat(parCentre.get("total").asInt()).isEqualTo(2);
        JsonNode cree = body(mvc.perform(with(post("/api/personnel"), admin).contentType(MediaType.APPLICATION_JSON).content(agent))
                .andExpect(status().isOk()).andReturn());
        assertThat(cree.get("provinceId").asLong()).isEqualTo(SALE);          // la province vient du centre
        assertThat(cree.get("centreNom").asText()).isEqualTo("Centre Tabriquet");
        mvc.perform(with(post("/api/personnel"), admin).contentType(MediaType.APPLICATION_JSON).content(agent)).andExpect(status().isConflict());
        mvc.perform(with(post("/api/personnel"), admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nom\":\"X\",\"prenom\":\"Y\",\"sexe\":\"Q\"}")).andExpect(status().isUnprocessableEntity());
        JsonNode maj = body(mvc.perform(with(put("/api/personnel/" + cree.get("id").asLong()), admin).contentType(MediaType.APPLICATION_JSON)
                .content(agent.replace("\"nbEnfants\":1", "\"nbEnfants\":2,\"actif\":false"))).andExpect(status().isOk()).andReturn());
        assertThat(maj.get("nbEnfants").asInt()).isEqualTo(2);
        assertThat(maj.get("actif").asBoolean()).isFalse();
    }

    @Test
    void provincialStillPicksAnActivityManagerWithoutSeeingThePersonnelPage() throws Exception {
        Cookie prov = login("prov.sale", "prov2026");
        // seuls l'identifiant et le nom des agents actifs du centre sont fournis (centre 2 : Benali et Alaoui ; Tazi est inactif)
        JsonNode options = body(mvc.perform(with(get("/api/centres/2/responsables"), prov)).andExpect(status().isOk()).andReturn());
        assertThat(options.toString()).contains("Benali Samira").contains("Alaoui Youssef").doesNotContain("Tazi");
        assertThat(options.get(0).size()).isEqualTo(2);                       // id + nom, rien d'autre (ni CIN, ni adresse)
        // centre d'une autre province : refusé ; le régional ne gère pas les centres
        mvc.perform(with(get("/api/centres/5/responsables"), prov)).andExpect(status().isForbidden());
        mvc.perform(with(get("/api/centres/2/responsables"), login("reg.rsk", "reg2026"))).andExpect(status().isForbidden());
        // le responsable choisi est bien enregistré
        mvc.perform(with(put("/api/centres/2/activites/2"), prov).contentType(MediaType.APPLICATION_JSON)
                .content("{\"responsableId\":2,\"capacite\":60}")).andExpect(status().isOk());
    }

    @Test
    void onlyAdminManagesTheActivityCatalogue() throws Exception {
        Cookie prov = login("prov.sale", "prov2026");
        Cookie admin = login("admin", "admin2026");
        mvc.perform(with(get("/api/admin/activites"), prov)).andExpect(status().isForbidden());

        JsonNode categories = body(mvc.perform(with(get("/api/admin/activites/categories"), admin))
                .andExpect(status().isOk()).andReturn());
        assertThat(categories.get(0).get("libelle").asText()).contains("›");

        String act = "{\"nom\":\"Cuisine collective\",\"nomAr\":\"الطبخ\",\"abreviation\":\"CUIS\",\"categorieId\":2,"
                + "\"typeActivite\":\"principale\"}";
        JsonNode cree = body(mvc.perform(with(post("/api/admin/activites"), admin).contentType(MediaType.APPLICATION_JSON).content(act))
                .andExpect(status().isOk()).andReturn());
        assertThat(cree.get("typeActivite").asText()).isEqualTo("PRINCIPALE");
        assertThat(cree.get("actif").asBoolean()).isTrue();
        mvc.perform(with(post("/api/admin/activites"), admin).contentType(MediaType.APPLICATION_JSON).content(act))
                .andExpect(status().isConflict());                       // nom déjà pris
        mvc.perform(with(post("/api/admin/activites"), prov).contentType(MediaType.APPLICATION_JSON).content(act))
                .andExpect(status().isForbidden());
        mvc.perform(with(post("/api/admin/activites"), admin).contentType(MediaType.APPLICATION_JSON)
                .content(act.replace("\"categorieId\":2", "\"categorieId\":999").replace("Cuisine collective", "Autre")))
                .andExpect(status().isUnprocessableEntity());

        // le provincial voit la nouvelle activité dans la liste de choix…
        long id = cree.get("id").asLong();
        JsonNode choix = body(mvc.perform(with(get("/api/activites"), prov)).andExpect(status().isOk()).andReturn());
        assertThat(choix.toString()).contains("Cuisine collective");

        // …jusqu'à ce que l'admin la retire du catalogue : elle n'est plus proposée ni ouvrable
        mvc.perform(with(put("/api/admin/activites/" + id), admin).contentType(MediaType.APPLICATION_JSON)
                .content(act.replace("}", ",\"actif\":false}"))).andExpect(status().isOk());
        choix = body(mvc.perform(with(get("/api/activites"), prov)).andExpect(status().isOk()).andReturn());
        assertThat(choix.toString()).doesNotContain("Cuisine collective");
        mvc.perform(with(post("/api/centres/4/activites"), prov).contentType(MediaType.APPLICATION_JSON)
                .content("{\"activiteId\":" + id + "}")).andExpect(status().isUnprocessableEntity());
    }

    // ------------------------------------------------------------ profil de l'utilisateur connecté

    @Test
    void userEditsOnlyOwnNameAndEmail() throws Exception {
        Cookie kenitra = login("prov.kenitra", "prov2026");
        JsonNode avant = body(mvc.perform(with(get("/api/auth/profil"), kenitra)).andExpect(status().isOk()).andReturn());
        assertThat(avant.get("login").asText()).isEqualTo("prov.kenitra");
        assertThat(avant.get("role").asText()).isEqualTo("PROVINCIAL");
        assertThat(avant.has("motDePasse")).isFalse();
        Long idKenitra = avant.get("id").asLong();

        // seuls nom et e-mail changent ; rôle, identifiant et province envoyés dans la requête sont ignorés
        JsonNode apres = body(mvc.perform(with(put("/api/auth/profil"), kenitra).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nom\":\"  Nouveau Nom \",\"email\":\"agent@exemple.ma\",\"role\":\"ADMIN\",\"login\":\"pirate\",\"provinceId\":2}"))
                .andExpect(status().isOk()).andReturn());
        assertThat(apres.get("nom").asText()).isEqualTo("Nouveau Nom");
        assertThat(apres.get("email").asText()).isEqualTo("agent@exemple.ma");
        assertThat(apres.get("role").asText()).isEqualTo("PROVINCIAL");
        assertThat(apres.get("login").asText()).isEqualTo("prov.kenitra");
        assertThat(apres.get("provinceId").asLong()).isEqualTo(KENITRA);
        em.flush();   // la lecture JDBC ci-dessous doit voir la modification faite via JPA
        assertThat(jdbc.queryForObject("SELECT nom FROM utilisateur WHERE id = ?", String.class, idKenitra)).isEqualTo("Nouveau Nom");

        // e-mail vidé -> NULL ; e-mail invalide, nom vide ou trop long -> refusés
        JsonNode sansEmail = body(mvc.perform(with(put("/api/auth/profil"), kenitra).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nom\":\"Nouveau Nom\",\"email\":\"\"}")).andExpect(status().isOk()).andReturn());
        assertThat(sansEmail.get("email").isNull()).isTrue();
        mvc.perform(with(put("/api/auth/profil"), kenitra).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nom\":\"X\",\"email\":\"pas-un-email\"}")).andExpect(status().isUnprocessableEntity());
        mvc.perform(with(put("/api/auth/profil"), kenitra).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nom\":\"  \"}")).andExpect(status().isUnprocessableEntity());
        mvc.perform(with(put("/api/auth/profil"), kenitra).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nom\":\"" + "x".repeat(121) + "\"}")).andExpect(status().isUnprocessableEntity());

        // les autres comptes ne sont pas touchés, et la modification est tracée
        assertThat(jdbc.queryForObject("SELECT nom FROM utilisateur WHERE login = 'admin'", String.class)).isNotEqualTo("Nouveau Nom");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM journal_audit WHERE action = 'PROFIL_MODIFIE' AND utilisateur_id = ?",
                Integer.class, idKenitra)).isGreaterThanOrEqualTo(2);

        // sans session : refus
        mvc.perform(get("/api/auth/profil")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/auth/profil").header("X-Requested-With", "test").contentType(MediaType.APPLICATION_JSON)
                .content("{\"nom\":\"X\"}")).andExpect(status().isUnauthorized());
    }

    @Test
    void userChangesOwnPassword() throws Exception {
        Cookie kenitra = login("prov.kenitra", "prov2026");
        jdbc.update("UPDATE utilisateur SET mot_de_passe_temporaire = TRUE WHERE login = 'prov.kenitra'");
        String json = "{\"ancien\":\"%s\",\"nouveau\":\"%s\"}";

        // ancien mot de passe faux, nouveau trop court, identique à l'ancien ou à l'identifiant : refusés
        mvc.perform(with(post("/api/auth/mot-de-passe"), kenitra).contentType(MediaType.APPLICATION_JSON)
                .content(json.formatted("mauvais", "Nouveau-mdp-2026"))).andExpect(status().isUnprocessableEntity());
        mvc.perform(with(post("/api/auth/mot-de-passe"), kenitra).contentType(MediaType.APPLICATION_JSON)
                .content(json.formatted("prov2026", "court"))).andExpect(status().isUnprocessableEntity());
        mvc.perform(with(post("/api/auth/mot-de-passe"), kenitra).contentType(MediaType.APPLICATION_JSON)
                .content(json.formatted("prov2026", "prov.kenitra"))).andExpect(status().isUnprocessableEntity());

        mvc.perform(with(post("/api/auth/mot-de-passe"), kenitra).contentType(MediaType.APPLICATION_JSON)
                .content(json.formatted("prov2026", "Nouveau-mdp-2026"))).andExpect(status().isOk());
        // le même mot de passe ne peut pas être « changé » vers lui-même
        mvc.perform(with(post("/api/auth/mot-de-passe"), kenitra).contentType(MediaType.APPLICATION_JSON)
                .content(json.formatted("Nouveau-mdp-2026", "Nouveau-mdp-2026"))).andExpect(status().isUnprocessableEntity());

        // l'indicateur « mot de passe temporaire » est levé, l'ancien mot de passe ne marche plus, le nouveau oui
        JsonNode moi = body(mvc.perform(with(get("/api/auth/me"), kenitra)).andExpect(status().isOk()).andReturn());
        assertThat(moi.get("motDePasseTemporaire").asBoolean()).isFalse();
        mvc.perform(post("/api/auth/login").header("X-Requested-With", "test").contentType(MediaType.APPLICATION_JSON)
                .content("{\"login\":\"prov.kenitra\",\"motDePasse\":\"prov2026\"}")).andExpect(status().isUnauthorized());
        login("prov.kenitra", "Nouveau-mdp-2026");
        assertThat(jdbc.queryForObject("SELECT mot_de_passe FROM utilisateur WHERE login = 'prov.kenitra'", String.class))
                .startsWith("{bcrypt}");
    }

    // ------------------------------------------------------------ fermeture d'un centre

    private JsonNode activiteDuCentre(JsonNode centre, long centreActiviteId) {
        for (JsonNode a : centre.get("activites")) {
            if (a.get("id").asLong() == centreActiviteId) return a;
        }
        throw new AssertionError("activité " + centreActiviteId + " absente");
    }

    @Test
    void closingACentreCeasesItsActivitiesAndOnlyTheAdminReopens() throws Exception {
        Cookie prov = login("prov.sale", "prov2026");
        Cookie admin = login("admin", "admin2026");
        Cookie provKenitra = login("prov.kenitra", "prov2026");
        // centre 3 (Salé) : activités 4 et 5 ouvertes ; on cesse déjà la 5 à la main
        mvc.perform(with(post("/api/centres/3/activites/5/cesser"), prov).contentType(MediaType.APPLICATION_JSON)
                .content("{\"date\":\"2026-01-31\",\"motif\":\"Cessation volontaire\"}")).andExpect(status().isOk());

        // fermer : motif obligatoire, pas de date future, province du compte uniquement
        mvc.perform(with(post("/api/centres/3/fermer"), prov).contentType(MediaType.APPLICATION_JSON)
                .content("{\"date\":\"2026-09-30\",\"motif\":\"ab\"}")).andExpect(status().isUnprocessableEntity());
        mvc.perform(with(post("/api/centres/3/fermer"), prov).contentType(MediaType.APPLICATION_JSON)
                .content("{\"date\":\"2999-01-01\",\"motif\":\"Travaux de réfection\"}")).andExpect(status().isUnprocessableEntity());
        mvc.perform(with(post("/api/centres/3/fermer"), provKenitra).contentType(MediaType.APPLICATION_JSON)
                .content("{\"date\":\"2026-09-30\",\"motif\":\"Travaux de réfection\"}")).andExpect(status().isForbidden());
        mvc.perform(with(post("/api/centres/3/fermer"), login("reg.rsk", "reg2026")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"date\":\"2026-09-30\",\"motif\":\"Travaux de réfection\"}")).andExpect(status().isForbidden());

        JsonNode ferme = body(mvc.perform(with(post("/api/centres/3/fermer"), prov).contentType(MediaType.APPLICATION_JSON)
                .content("{\"date\":\"2026-09-30\",\"motif\":\"Travaux de réfection\"}")).andExpect(status().isOk()).andReturn());
        assertThat(ferme.get("dateFermeture").asText()).isEqualTo("2026-09-30");
        assertThat(ferme.get("motifFermeture").asText()).isEqualTo("Travaux de réfection");
        assertThat(activiteDuCentre(ferme, 4).get("dateCessation").asText()).isEqualTo("2026-09-30");
        assertThat(activiteDuCentre(ferme, 4).get("motifCessation").asText()).contains("Fermeture du centre");
        assertThat(activiteDuCentre(ferme, 5).get("dateCessation").asText()).isEqualTo("2026-01-31");   // cessée avant : inchangée

        // déjà fermé ; plus d'activité ajoutable ; le centre sort de la saisie d'octobre
        mvc.perform(with(post("/api/centres/3/fermer"), prov).contentType(MediaType.APPLICATION_JSON)
                .content("{\"motif\":\"Travaux de réfection\"}")).andExpect(status().isConflict());
        mvc.perform(with(post("/api/centres/3/activites"), prov).contentType(MediaType.APPLICATION_JSON)
                .content("{\"activiteId\":1}")).andExpect(status().isConflict());
        JsonNode octobre = saisie(prov, SALE);
        for (JsonNode l : octobre.get("lignes")) {
            assertThat(l.get("centreActiviteId").asLong()).isNotIn(4L, 5L);
        }
        JsonNode liste = body(mvc.perform(with(get("/api/centres?q=Hay Salam"), prov)).andExpect(status().isOk()).andReturn());
        assertThat(liste.get("content").get(0).get("ferme").asBoolean()).isTrue();

        // seul l'admin rouvre (centre et activités)
        mvc.perform(with(post("/api/centres/3/rouvrir"), prov)).andExpect(status().isForbidden());
        mvc.perform(with(post("/api/centres/3/activites/5/rouvrir"), prov)).andExpect(status().isForbidden());
        mvc.perform(with(post("/api/centres/3/activites/5/rouvrir"), admin)).andExpect(status().isConflict());   // centre encore fermé
        JsonNode rouvert = body(mvc.perform(with(post("/api/centres/3/rouvrir"), admin)).andExpect(status().isOk()).andReturn());
        assertThat(rouvert.get("dateFermeture").isNull()).isTrue();
        assertThat(activiteDuCentre(rouvert, 4).get("dateCessation").isNull()).isTrue();                  // rouverte avec le centre
        assertThat(activiteDuCentre(rouvert, 5).get("dateCessation").asText()).isEqualTo("2026-01-31");  // cessée à la main : reste cessée
        mvc.perform(with(post("/api/centres/3/rouvrir"), admin)).andExpect(status().isConflict());        // pas fermé
        JsonNode apres = body(mvc.perform(with(post("/api/centres/3/activites/5/rouvrir"), admin)).andExpect(status().isOk()).andReturn());
        assertThat(activiteDuCentre(apres, 5).get("dateCessation").isNull()).isTrue();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM journal_audit WHERE action IN ('CENTRE_FERME','CENTRE_ROUVERT')", Integer.class)).isEqualTo(2);
    }

    // ------------------------------------------------------------ renvoi pour correction

    @Test
    void adminCanReturnAValidatedSubmissionForCorrection() throws Exception {
        Cookie prov = login("prov.sale", "prov2026");
        Cookie admin = login("admin", "admin2026");
        String q = "?periodeId=" + OCTOBRE + "&provinceId=" + SALE;
        mvc.perform(with(put("/api/statistiques/lignes" + q), prov).contentType(MediaType.APPLICATION_JSON).content(saisieComplete()))
                .andExpect(status().isOk());
        // brouillon : rien à renvoyer
        mvc.perform(with(post("/api/statistiques/renvoyer" + q), admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"motif\":\"Vérifier les chiffres\"}")).andExpect(status().isConflict());
        mvc.perform(with(post("/api/statistiques/soumettre" + q), prov)).andExpect(status().isOk());
        mvc.perform(with(post("/api/statistiques/valider" + q), admin)).andExpect(status().isOk());
        assertThat(saisie(admin, SALE).get("statut").asText()).isEqualTo("VALIDE");

        // validée : l'admin peut quand même la renvoyer, avec un motif
        mvc.perform(with(post("/api/statistiques/renvoyer" + q), admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"motif\":\"ab\"}")).andExpect(status().isUnprocessableEntity());
        JsonNode renvoyee = body(mvc.perform(with(post("/api/statistiques/renvoyer" + q), admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"motif\":\"Les féminins de Tabriquet sont à revoir\"}")).andExpect(status().isOk()).andReturn());
        assertThat(renvoyee.get("statut").asText()).isEqualTo("A_CORRIGER");
        assertThat(renvoyee.get("motifRenvoi").asText()).contains("Tabriquet");
        // le provincial ne peut pas renvoyer ; il corrige et soumet de nouveau
        mvc.perform(with(post("/api/statistiques/renvoyer" + q), prov).contentType(MediaType.APPLICATION_JSON)
                .content("{\"motif\":\"Je me renvoie la saisie\"}")).andExpect(status().isForbidden());
        mvc.perform(with(put("/api/statistiques/lignes" + q), prov).contentType(MediaType.APPLICATION_JSON).content(saisieComplete()))
                .andExpect(status().isOk());
        mvc.perform(with(post("/api/statistiques/soumettre" + q), prov)).andExpect(status().isOk());
        assertThat(saisie(admin, SALE).get("statut").asText()).isEqualTo("SOUMIS");

        // période clôturée : il faut d'abord la rouvrir (possible alors que d'autres périodes sont ouvertes)
        mvc.perform(with(post("/api/statistiques/valider" + q), admin)).andExpect(status().isOk());
        mvc.perform(with(post("/api/periodes/" + OCTOBRE + "/cloturer"), admin)).andExpect(status().isOk());
        mvc.perform(with(post("/api/statistiques/renvoyer" + q), admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"motif\":\"Correction après clôture\"}")).andExpect(status().isConflict());
        mvc.perform(with(post("/api/periodes/" + OCTOBRE + "/rouvrir"), admin)).andExpect(status().isOk());
        mvc.perform(with(post("/api/statistiques/renvoyer" + q), admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"motif\":\"Correction après clôture\"}")).andExpect(status().isOk());
    }

    // ------------------------------------------------------------ total des bénéficiaires

    @Test
    void literacyIsNoLongerEnteredAndTheStoredValueIsKept() throws Exception {
        Cookie prov = login("prov.sale", "prov2026");
        JsonNode vue = saisie(prov, SALE);
        JsonNode valeurs = vue.get("lignes").get(0).get("valeurs");
        assertThat(valeurs.has("alphabetisation")).isFalse();
        assertThat(valeurs.fieldNames().next()).isEqualTo("masculins");
        assertThat(valeurs.size()).isEqualTo(7);

        mvc.perform(with(put("/api/statistiques/lignes?periodeId=" + OCTOBRE + "&provinceId=" + SALE), prov)
                .contentType(MediaType.APPLICATION_JSON).content(saisieComplete())).andExpect(status().isOk());
        // une ancienne valeur d'alphabétisation (migrée) n'est pas effacée par une nouvelle saisie
        em.flush();
        jdbc.update("UPDATE statistique SET alphabetisation = 42 WHERE periode_id = ? AND centre_activite_id = 2", OCTOBRE);
        em.clear();   // la requête suivante relit la ligne en base, comme en production
        mvc.perform(with(put("/api/statistiques/lignes?periodeId=" + OCTOBRE + "&provinceId=" + SALE), prov)
                .contentType(MediaType.APPLICATION_JSON).content(saisieComplete())).andExpect(status().isOk());
        em.flush();
        assertThat(jdbc.queryForObject("SELECT alphabetisation FROM statistique WHERE periode_id = ? AND centre_activite_id = 2",
                Integer.class, OCTOBRE)).isEqualTo(42);
        // la soumission n'exige plus que 7 indicateurs
        mvc.perform(with(post("/api/statistiques/soumettre?periodeId=" + OCTOBRE + "&provinceId=" + SALE), prov)).andExpect(status().isOk());
    }

    // ------------------------------------------------------------ extraction sur une plage de périodes

    private org.apache.poi.ss.usermodel.Sheet feuille(MvcResult r) throws Exception {
        return new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(r.getResponse().getContentAsByteArray())).getSheetAt(0);
    }

    @Test
    void extractionOverAPeriodRangeInDetailAndCumulModes() throws Exception {
        Cookie admin = login("admin", "admin2026");
        Cookie prov = login("prov.sale", "prov2026");
        // octobre : mêmes activités que septembre, avec +1 homme et +1 femme (de quoi vérifier un cumul sur deux mois)
        jdbc.update("INSERT INTO statistique (centre_activite_id, periode_id, masculins, feminins, agents_titulaires, agents_vacataires,"
                + " agents_volontaires, agents_associations, agents_autre_dep, etat_centre)"
                + " SELECT centre_activite_id, ?, masculins + 1, feminins + 1, agents_titulaires, agents_vacataires, agents_volontaires,"
                + " agents_associations, agents_autre_dep, etat_centre FROM statistique WHERE periode_id = 1", OCTOBRE);

        // DETAIL : une ligne par centre, activité et mois (5 activités x 2 mois), avec le total calculé
        MvcResult detail = mvc.perform(with(get("/api/statistiques/extraction.xlsx?du=1&au=" + OCTOBRE), admin))
                .andExpect(status().isOk()).andReturn();
        assertThat(detail.getResponse().getHeader("Content-Disposition")).contains("extraction-2026-09_2026-10-detail.xlsx");
        org.apache.poi.ss.usermodel.Sheet d = feuille(detail);
        assertThat(d.getRow(0).getCell(4).getStringCellValue()).isEqualTo("Mois");
        assertThat(d.getRow(0).getCell(7).getStringCellValue()).isEqualTo("Total bénéficiaires");
        assertThat(d.getLastRowNum()).isEqualTo(10);
        for (int r = 1; r <= d.getLastRowNum(); r++) {
            assertThat(d.getRow(r).getCell(7).getNumericCellValue())
                    .isEqualTo(d.getRow(r).getCell(5).getNumericCellValue() + d.getRow(r).getCell(6).getNumericCellValue());
        }

        // CUMUL : une ligne par centre et activité, valeurs additionnées, nombre de mois saisis
        MvcResult cumul = mvc.perform(with(get("/api/statistiques/extraction.xlsx?du=1&au=" + OCTOBRE + "&mode=CUMUL"), admin))
                .andExpect(status().isOk()).andReturn();
        org.apache.poi.ss.usermodel.Sheet c = feuille(cumul);
        assertThat(c.getLastRowNum()).isEqualTo(5);
        assertThat(c.getRow(0).getCell(3).getStringCellValue()).isEqualTo("Mois saisis");
        boolean trouve = false;
        for (int r = 1; r <= c.getLastRowNum(); r++) {
            if (c.getRow(r).getCell(1).getStringCellValue().equals("Centre Tabriquet") && c.getRow(r).getCell(2).getStringCellValue().equals("Alphabétisation")) {
                assertThat(c.getRow(r).getCell(3).getNumericCellValue()).isEqualTo(2);        // 2 mois
                assertThat(c.getRow(r).getCell(4).getNumericCellValue()).isEqualTo(30 + 31);   // masculins : 30 + (30 + 1)
                assertThat(c.getRow(r).getCell(5).getNumericCellValue()).isEqualTo(30 + 31);   // féminins
                assertThat(c.getRow(r).getCell(6).getNumericCellValue()).isEqualTo(122);       // total
                trouve = true;
            }
        }
        assertThat(trouve).isTrue();

        // une seule période : une seule colonne de mois ; plage sans statistiques : feuille vide
        assertThat(feuille(mvc.perform(with(get("/api/statistiques/extraction.xlsx?du=1&au=1"), admin)).andExpect(status().isOk()).andReturn())
                .getLastRowNum()).isEqualTo(5);
        assertThat(feuille(mvc.perform(with(get("/api/statistiques/extraction.xlsx?du=" + OCTOBRE + "&au=" + OCTOBRE + "&provinceId=" + KENITRA), admin))
                .andExpect(status().isOk()).andReturn()).getLastRowNum()).isEqualTo(0);   // Kénitra : rien de saisi en octobre, seulement l'en-tête

        // périmètre : le provincial ne voit que sa province ; autre province refusée
        assertThat(feuille(mvc.perform(with(get("/api/statistiques/extraction.xlsx?du=1&au=" + OCTOBRE), prov)).andExpect(status().isOk()).andReturn())
                .getLastRowNum()).isEqualTo(10);
        mvc.perform(with(get("/api/statistiques/extraction.xlsx?du=1&au=" + OCTOBRE + "&provinceId=" + KENITRA), prov)).andExpect(status().isForbidden());

        // plage inversée, mode inconnu, période inconnue : refusés
        mvc.perform(with(get("/api/statistiques/extraction.xlsx?du=" + OCTOBRE + "&au=1"), admin)).andExpect(status().isUnprocessableEntity());
        mvc.perform(with(get("/api/statistiques/extraction.xlsx?du=1&au=" + OCTOBRE + "&mode=X"), admin)).andExpect(status().isUnprocessableEntity());
        mvc.perform(with(get("/api/statistiques/extraction.xlsx?du=1&au=9999"), admin)).andExpect(status().isNotFound());
        mvc.perform(get("/api/statistiques/extraction.xlsx?du=1&au=" + OCTOBRE)).andExpect(status().isUnauthorized());
    }

    @Test
    void extractionPdfListsTheMonthsAndTotals() throws Exception {
        Cookie prov = login("prov.sale", "prov2026");
        byte[] data = mvc.perform(with(get("/api/statistiques/extraction.pdf?du=1&au=" + OCTOBRE), prov))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(data, 0, 5, java.nio.charset.StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        com.lowagie.text.pdf.PdfReader reader = new com.lowagie.text.pdf.PdfReader(data);
        String texte = new com.lowagie.text.pdf.parser.PdfTextExtractor(reader).getTextFromPage(1);
        assertThat(texte).contains("Extraction").contains("Salé").contains("Septembre 2026 – Octobre 2026")
                .contains("Détail par mois").contains("09/2026").contains("Total province");
        assertThat(texte).contains("Centre Tabriquet").doesNotContainPattern("[\\u0600-\\u06FF]");   // pas de nom arabe
        byte[] cumul = mvc.perform(with(get("/api/statistiques/extraction.pdf?du=1&au=" + OCTOBRE + "&mode=CUMUL"), prov))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        String t2 = new com.lowagie.text.pdf.parser.PdfTextExtractor(new com.lowagie.text.pdf.PdfReader(cumul)).getTextFromPage(1);
        assertThat(t2).contains("Cumul sur la plage").contains("Mois saisis");
        mvc.perform(with(get("/api/statistiques/extraction.pdf?du=1&au=" + OCTOBRE + "&provinceId=" + KENITRA), prov)).andExpect(status().isForbidden());
    }
}
