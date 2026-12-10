-- Le code d'un centre devient facultatif. La contrainte d'unicité reste : MySQL accepte plusieurs NULL.
ALTER TABLE centre MODIFY code VARCHAR(30) NULL;
