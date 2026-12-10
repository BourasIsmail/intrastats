package ma.entraide.intranet.centre;

import ma.entraide.intranet.centre.ActiviteRepository;
import ma.entraide.intranet.centre.CentreActiviteRepository;
import ma.entraide.intranet.centre.CentreRepository;
import ma.entraide.intranet.common.AuditService;
import ma.entraide.intranet.common.BusinessException;
import ma.entraide.intranet.personnel.Personnel;
import ma.entraide.intranet.personnel.PersonnelRepository;
import ma.entraide.intranet.security.CurrentUser;
import ma.entraide.intranet.territoire.Province;
import ma.entraide.intranet.territoire.ScopeService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class CentreService {

    public record FoncierForm(String propriete, String situationFonciere, String proprietaire,
                              BigDecimal loyerMensuel, BigDecimal chargesLocatives, String numeroContrat,
                              LocalDate dateContrat, String avenant) {}

    public record EquipementForm(boolean eau, boolean electricite, boolean assainissement, boolean telephone,
                                 boolean internet, int nbOrdinateurs, int nbImprimantes) {}

    public record CentreForm(String code, String nomFr, String nomAr, String categorie, String type,
                             Long provinceId, Long communeId, String milieu, String adresse,
                             BigDecimal latitude, BigDecimal longitude, boolean positionExacte,
                             LocalDate dateConstruction, String telephone, String responsable,
                             FoncierForm foncier, EquipementForm equipement) {}

    public static final List<String> GESTIONS = List.of("ENTRAIDE_NATIONALE", "ASSOCIATION", "COGESTION", "AUTRE");

    public record ActiviteForm(Long activiteId, LocalDate dateOuverture, Integer capacite, Long responsableId,
                               Integer superficie, String gestion, String gestionAutre, String partenaire,
                               LocalDate dateConvention) {}

    private final CentreRepository centres;
    private final ActiviteRepository activites;
    private final CentreActiviteRepository centreActivites;
    private final CentreFoncierRepository fonciers;
    private final CentreEquipementRepository equipements;
    private final PersonnelRepository personnel;
    private final ScopeService scope;
    private final AuditService audit;

    public CentreService(CentreRepository centres, ActiviteRepository activites,
                         CentreActiviteRepository centreActivites, CentreFoncierRepository fonciers,
                         CentreEquipementRepository equipements, PersonnelRepository personnel,
                         ScopeService scope, AuditService audit) {
        this.centres = centres;
        this.activites = activites;
        this.centreActivites = centreActivites;
        this.fonciers = fonciers;
        this.equipements = equipements;
        this.personnel = personnel;
        this.scope = scope;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public Optional<CentreFoncier> foncierOf(Long centreId) {
        return fonciers.findById(centreId);
    }

    @Transactional(readOnly = true)
    public Optional<CentreEquipement> equipementOf(Long centreId) {
        return equipements.findById(centreId);
    }

    private void saveExtras(Long centreId, CentreForm f) {
        if (f.foncier() != null) {
            FoncierForm x = f.foncier();
            CentreFoncier c = fonciers.findById(centreId).orElseGet(() -> {
                CentreFoncier n = new CentreFoncier();
                n.setCentreId(centreId);
                return n;
            });
            c.setPropriete(x.propriete());
            c.setSituationFonciere(x.situationFonciere());
            c.setProprietaire(x.proprietaire());
            c.setLoyerMensuel(x.loyerMensuel());
            c.setChargesLocatives(x.chargesLocatives());
            c.setNumeroContrat(x.numeroContrat());
            c.setDateContrat(x.dateContrat());
            c.setAvenant(x.avenant());
            fonciers.save(c);
        }
        if (f.equipement() != null) {
            EquipementForm x = f.equipement();
            if (x.nbOrdinateurs() < 0 || x.nbImprimantes() < 0) {
                throw BusinessException.invalid("Équipements invalides", List.of("nombres : positifs ou nuls"));
            }
            CentreEquipement c = equipements.findById(centreId).orElseGet(() -> {
                CentreEquipement n = new CentreEquipement();
                n.setCentreId(centreId);
                return n;
            });
            c.setEau(x.eau());
            c.setElectricite(x.electricite());
            c.setAssainissement(x.assainissement());
            c.setTelephone(x.telephone());
            c.setInternet(x.internet());
            c.setNbOrdinateurs(x.nbOrdinateurs());
            c.setNbImprimantes(x.nbImprimantes());
            equipements.save(c);
        }
    }

    @Transactional(readOnly = true)
    public Page<Centre> search(CurrentUser user, Long provinceId, String q, int page, int size) {
        List<Long> visible = scope.visibleProvinces(user).stream().map(Province::getId).toList();
        if (visible.isEmpty()) {
            return Page.empty();
        }
        if (provinceId != null && !visible.contains(provinceId)) {
            throw BusinessException.forbidden("Cette province est hors de votre périmètre");
        }
        String like = "%" + (q == null ? "" : q.trim().toLowerCase()) + "%";
        return centres.search(visible, provinceId, like, PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100)));
    }

    @Transactional(readOnly = true)
    public Centre get(CurrentUser user, Long id) {
        Centre c = centres.findById(id).orElseThrow(() -> BusinessException.notFound("Centre introuvable"));
        scope.assertCanRead(user, c.getProvinceId());
        return c;
    }

    @Transactional(readOnly = true)
    /** Pour chaque centre : [nombre d'activités, nombre d'activités actives aujourd'hui (non cessées)]. */
    public Map<Long, int[]> activityStats(List<Centre> list) {
        if (list.isEmpty()) {
            return Map.of();
        }
        java.time.LocalDate aujourdHui = java.time.LocalDate.now();
        Map<Long, List<CentreActivite>> byCentre = centreActivites
                .findByCentreIdIn(list.stream().map(Centre::getId).toList()).stream()
                .collect(Collectors.groupingBy(CentreActivite::getCentreId));
        return list.stream().collect(Collectors.toMap(Centre::getId, c -> {
            List<CentreActivite> as = byCentre.getOrDefault(c.getId(), List.of());
            int actives = (int) as.stream().filter(a -> a.getDateCessation() == null || !a.getDateCessation().isBefore(aujourdHui)).count();
            return new int[]{as.size(), actives};
        }));
    }

    @Transactional(readOnly = true)
    public List<CentreActivite> activitiesOf(Long centreId) {
        return centreActivites.findByCentreId(centreId);
    }

    @Transactional(readOnly = true)
    public Map<Long, Activite> activityCatalog() {
        return activites.findAll().stream().collect(Collectors.toMap(Activite::getId, Function.identity()));
    }

    @Transactional(readOnly = true)
    public List<Activite> catalog() {
        return activites.findAllByOrderByNomAsc();
    }

    @Transactional
    public Centre create(CurrentUser user, CentreForm f) {
        Long provinceId = user.isAdmin() ? f.provinceId() : user.provinceId();
        if (provinceId == null) {
            throw BusinessException.invalid("Province obligatoire", List.of("provinceId : obligatoire"));
        }
        scope.assertCanWrite(user, provinceId);
        if (code(f) != null && centres.existsByCode(code(f))) {
            throw BusinessException.conflict("Ce code de centre existe déjà");
        }
        Centre c = new Centre();
        apply(c, f, provinceId);
        c.setCreatedBy(user.id());
        c.setUpdatedBy(user.id());
        c = centres.save(c);
        saveExtras(c.getId(), f);
        audit.log(user.id(), "CENTRE_CREE", "centre", c.getId(), c.getCode());
        return c;
    }

    @Transactional
    public Centre update(CurrentUser user, Long id, CentreForm f) {
        Centre c = centres.findById(id).orElseThrow(() -> BusinessException.notFound("Centre introuvable"));
        scope.assertCanWrite(user, c.getProvinceId());
        // Un provincial ne peut pas déplacer un centre vers une autre province.
        Long provinceId = user.isAdmin() && f.provinceId() != null ? f.provinceId() : c.getProvinceId();
        if (code(f) != null && !code(f).equals(c.getCode()) && centres.existsByCode(code(f))) {
            throw BusinessException.conflict("Ce code de centre existe déjà");
        }
        apply(c, f, provinceId);
        c.setUpdatedBy(user.id());
        c.setUpdatedAt(Instant.now());
        audit.log(user.id(), "CENTRE_MODIFIE", "centre", id, c.getCode());
        c = centres.save(c);
        saveExtras(id, f);
        return c;
    }

    @Transactional
    public CentreActivite openActivity(CurrentUser user, Long centreId, ActiviteForm f) {
        Centre c = centres.findById(centreId).orElseThrow(() -> BusinessException.notFound("Centre introuvable"));
        scope.assertCanWrite(user, c.getProvinceId());
        if (c.isFerme()) {
            throw BusinessException.conflict("Ce centre est fermé : seul l'administrateur peut le rouvrir");
        }
        if (f.activiteId() == null || !activites.existsById(f.activiteId())) {
            throw BusinessException.invalid("Activité inconnue", List.of("activiteId : inconnue"));
        }
        if (!activites.findById(f.activiteId()).map(Activite::isActif).orElse(false)) {
            throw BusinessException.invalid("Activité retirée du catalogue", List.of("activiteId : activité inactive"));
        }
        if (centreActivites.existsByCentreIdAndActiviteId(centreId, f.activiteId())) {
            throw BusinessException.conflict("Cette activité existe déjà dans ce centre");
        }
        CentreActivite ca = new CentreActivite();
        ca.setCentreId(centreId);
        ca.setActiviteId(f.activiteId());
        applyActivity(ca, c, f);
        ca = centreActivites.save(ca);
        audit.log(user.id(), "ACTIVITE_OUVERTE", "centre_activite", ca.getId(), "centre " + centreId);
        return ca;
    }

    @Transactional
    public CentreActivite updateActivity(CurrentUser user, Long centreId, Long centreActiviteId, ActiviteForm f) {
        Centre c = centres.findById(centreId).orElseThrow(() -> BusinessException.notFound("Centre introuvable"));
        scope.assertCanWrite(user, c.getProvinceId());
        CentreActivite ca = centreActivites.findById(centreActiviteId)
                .filter(a -> a.getCentreId().equals(centreId))
                .orElseThrow(() -> BusinessException.notFound("Activité du centre introuvable"));
        applyActivity(ca, c, f);
        audit.log(user.id(), "ACTIVITE_MODIFIEE", "centre_activite", centreActiviteId, "centre " + centreId);
        return centreActivites.save(ca);
    }

    /** Valide et copie les champs du formulaire « Données relatives à l'activité dans le centre ». */
    private void applyActivity(CentreActivite ca, Centre centre, ActiviteForm f) {
        List<String> erreurs = new ArrayList<>();
        if (f.capacite() != null && (f.capacite() < 1 || f.capacite() > 99999)) {
            erreurs.add("capacité d'accueil : entre 1 et 99999");
        }
        if (f.superficie() != null && (f.superficie() < 1 || f.superficie() > 999999)) {
            erreurs.add("superficie : entre 1 et 999999 m²");
        }
        String gestion = f.gestion() == null || f.gestion().isBlank() ? null : f.gestion().trim();
        if (gestion != null && !GESTIONS.contains(gestion)) {
            erreurs.add("gestion : valeur inconnue");
        }
        String gestionAutre = f.gestionAutre() == null || f.gestionAutre().isBlank() ? null : f.gestionAutre().trim();
        if ("AUTRE".equals(gestion) && gestionAutre == null) {
            erreurs.add("gestion : précisez « autre »");
        }
        String partenaire = f.partenaire() == null || f.partenaire().isBlank() ? null : f.partenaire().trim();
        if (f.dateConvention() != null && partenaire == null) {
            erreurs.add("convention : indiquez l'association partenaire");
        }
        Personnel responsable = null;
        if (f.responsableId() != null) {
            responsable = personnel.findById(f.responsableId()).orElse(null);
            if (responsable == null) {
                erreurs.add("responsable : agent inconnu");
            } else if (!responsable.getProvinceId().equals(centre.getProvinceId())) {
                erreurs.add("responsable : l'agent doit appartenir à la province du centre");
            }
        }
        if (!erreurs.isEmpty()) {
            throw BusinessException.invalid("Activité du centre invalide", erreurs);
        }
        ca.setDateOuverture(f.dateOuverture() == null
                ? (ca.getDateOuverture() == null ? LocalDate.now() : ca.getDateOuverture()) : f.dateOuverture());
        ca.setCapacite(f.capacite());
        ca.setResponsableId(responsable == null ? null : responsable.getId());
        if (responsable != null) {
            ca.setResponsable(null); // ancien texte libre remplacé par l'agent choisi
        }
        ca.setSuperficie(f.superficie());
        ca.setGestion(gestion);
        ca.setGestionAutre("AUTRE".equals(gestion) ? gestionAutre : null);
        ca.setPartenaire(partenaire);
        ca.setDateConvention(partenaire == null ? null : f.dateConvention());
    }

    /** Nom de l'agent responsable (ou ancien texte libre repris de l'ancienne base). */
    @Transactional(readOnly = true)
    public Map<Long, String> responsableNames(List<CentreActivite> list) {
        List<Long> ids = list.stream().map(CentreActivite::getResponsableId).filter(Objects::nonNull).distinct().toList();
        return personnel.findByIdIn(ids).stream()
                .collect(Collectors.toMap(Personnel::getId, p -> p.getNom() + " " + p.getPrenom()));
    }

    /**
     * Fermeture d'un centre (admin, ou provincial dans sa province) : le centre reçoit une date et un motif de
     * fermeture, et toutes ses activités encore ouvertes sont cessées à cette date. Seul l'admin peut rouvrir.
     */
    @Transactional
    public Centre close(CurrentUser user, Long id, LocalDate date, String motif) {
        Centre c = centres.findById(id).orElseThrow(() -> BusinessException.notFound("Centre introuvable"));
        scope.assertCanWrite(user, c.getProvinceId());
        if (c.isFerme()) {
            throw BusinessException.conflict("Ce centre est déjà fermé");
        }
        if (motif == null || motif.trim().length() < 5) {
            throw BusinessException.invalid("Motif obligatoire pour fermer un centre",
                    List.of("motif : 5 caractères minimum"));
        }
        LocalDate jour = date == null ? LocalDate.now() : date;
        if (jour.isAfter(LocalDate.now())) {
            throw BusinessException.invalid("Date de fermeture invalide", List.of("date : pas dans le futur"));
        }
        String texte = motif.trim();
        c.setDateFermeture(jour);
        c.setMotifFermeture(texte.length() > 255 ? texte.substring(0, 255) : texte);
        c.setUpdatedBy(user.id());
        c.setUpdatedAt(Instant.now());
        String motifActivite = "Fermeture du centre : " + texte;
        for (CentreActivite ca : centreActivites.findByCentreId(id)) {
            if (ca.getDateCessation() == null) {
                ca.setDateCessation(jour.isBefore(ca.getDateOuverture()) ? ca.getDateOuverture() : jour);
                ca.setMotifCessation(motifActivite.length() > 255 ? motifActivite.substring(0, 255) : motifActivite);
                ca.setFermeeAvecCentre(true);
                centreActivites.save(ca);
            }
        }
        audit.log(user.id(), "CENTRE_FERME", "centre", id, c.getCode() + " : " + texte);
        return centres.save(c);
    }

    /** Réouverture d'un centre fermé (admin) : rouvre aussi les activités qui avaient été cessées par la fermeture. */
    @Transactional
    public Centre reopen(CurrentUser user, Long id) {
        Centre c = centres.findById(id).orElseThrow(() -> BusinessException.notFound("Centre introuvable"));
        if (!c.isFerme()) {
            throw BusinessException.conflict("Ce centre n'est pas fermé");
        }
        c.setDateFermeture(null);
        c.setMotifFermeture(null);
        c.setUpdatedBy(user.id());
        c.setUpdatedAt(Instant.now());
        for (CentreActivite ca : centreActivites.findByCentreId(id)) {
            if (ca.isFermeeAvecCentre()) {
                ca.setDateCessation(null);
                ca.setMotifCessation(null);
                ca.setFermeeAvecCentre(false);
                centreActivites.save(ca);
            }
        }
        audit.log(user.id(), "CENTRE_ROUVERT", "centre", id, c.getCode());
        return centres.save(c);
    }

    /** Réouverture d'une activité cessée (admin). Le centre doit être ouvert. */
    @Transactional
    public CentreActivite reopenActivity(CurrentUser user, Long centreId, Long centreActiviteId) {
        Centre c = centres.findById(centreId).orElseThrow(() -> BusinessException.notFound("Centre introuvable"));
        if (c.isFerme()) {
            throw BusinessException.conflict("Rouvrez d'abord le centre");
        }
        CentreActivite ca = centreActivites.findById(centreActiviteId)
                .filter(a -> a.getCentreId().equals(centreId))
                .orElseThrow(() -> BusinessException.notFound("Activité du centre introuvable"));
        if (ca.getDateCessation() == null) {
            throw BusinessException.conflict("Cette activité n'est pas cessée");
        }
        ca.setDateCessation(null);
        ca.setMotifCessation(null);
        ca.setFermeeAvecCentre(false);
        audit.log(user.id(), "ACTIVITE_ROUVERTE_ADMIN", "centre_activite", centreActiviteId, "centre " + centreId);
        return centreActivites.save(ca);
    }

    public record ResponsableOption(Long id, String nom) {}

    /**
     * Agents actifs du centre, proposés comme responsable d'une activité. Seuls l'identifiant et le nom sont fournis :
     * la page Personnel, elle, est réservée à l'administrateur.
     */
    @Transactional(readOnly = true)
    public List<ResponsableOption> responsablesPossibles(CurrentUser user, Long centreId) {
        Centre c = centres.findById(centreId).orElseThrow(() -> BusinessException.notFound("Centre introuvable"));
        scope.assertCanWrite(user, c.getProvinceId());
        return personnel.findByCentreIdAndActifTrueOrderByNomAscPrenomAsc(centreId).stream()
                .map(p -> new ResponsableOption(p.getId(), p.getNom() + " " + p.getPrenom()))
                .toList();
    }

    @Transactional
    public CentreActivite closeActivity(CurrentUser user, Long centreId, Long centreActiviteId,
                                        LocalDate date, String motif) {
        Centre c = centres.findById(centreId).orElseThrow(() -> BusinessException.notFound("Centre introuvable"));
        scope.assertCanWrite(user, c.getProvinceId());
        CentreActivite ca = centreActivites.findById(centreActiviteId)
                .filter(a -> a.getCentreId().equals(centreId))
                .orElseThrow(() -> BusinessException.notFound("Activité du centre introuvable"));
        ca.setDateCessation(date == null ? LocalDate.now() : date);
        ca.setMotifCessation(motif);
        audit.log(user.id(), "ACTIVITE_CESSEE", "centre_activite", centreActiviteId, motif);
        return centreActivites.save(ca);
    }

    /** Code saisi, nettoyé ; null s'il est vide (le code est facultatif). */
    private static String code(CentreForm f) {
        return f.code() == null || f.code().isBlank() ? null : f.code().trim();
    }

    private void apply(Centre c, CentreForm f, Long provinceId) {
        c.setCode(code(f));
        c.setNomFr(f.nomFr());
        c.setNomAr(f.nomAr());
        c.setCategorie(f.categorie());
        c.setType(f.type());
        c.setProvinceId(provinceId);
        c.setCommuneId(f.communeId());
        c.setMilieu(f.milieu());
        c.setAdresse(f.adresse());
        c.setLatitude(f.latitude());
        c.setLongitude(f.longitude());
        c.setPositionExacte(f.positionExacte());
        c.setDateConstruction(f.dateConstruction());
        c.setTelephone(f.telephone());
        c.setResponsable(f.responsable());
    }
}
