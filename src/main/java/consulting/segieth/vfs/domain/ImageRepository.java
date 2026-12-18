package consulting.segieth.vfs.domain;

import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

public interface ImageRepository extends JpaRepository<ImageFile, Long>, JpaSpecificationExecutor<ImageFile> {

    Slice<ImageFile> findAllBy(Pageable pageable);
    List<ImageFile> findAll();

    ImageFile findByAddress(String address);
    ImageFile findBySystemAndAddress(String system,String address);

    @Query("SELECT i FROM ImageFile i WHERE " +
           "(:query IS NULL OR :query = '' OR " +
           "LOWER(i.name) LIKE LOWER(CONCAT('%', :query, '%')) OR " +
           "LOWER(i.address) LIKE LOWER(CONCAT('%', :query, '%')) OR " +
           "LOWER(i.description) LIKE LOWER(CONCAT('%', :query, '%')))")
    Slice<ImageFile> findByQuery(@org.springframework.data.repository.query.Param("query") String query, Pageable pageable);

    /** Anzahl Treffer zu {@link #findByQuery}; gleiche Bedingung. */
    @Query("SELECT COUNT(i) FROM ImageFile i WHERE " +
           "(:query IS NULL OR :query = '' OR " +
           "LOWER(i.name) LIKE LOWER(CONCAT('%', :query, '%')) OR " +
           "LOWER(i.address) LIKE LOWER(CONCAT('%', :query, '%')) OR " +
           "LOWER(i.description) LIKE LOWER(CONCAT('%', :query, '%')))")
    long countByQuery(@org.springframework.data.repository.query.Param("query") String query);

    /**
     * Ordner d ist ein echter Vorfahr von i: nach seiner Adresse folgt ein Trenner (oder sie
     * endet mit einem, wie bei D:\), damit D:\Fotos2 nicht als Unterordner von D:\Fotos gilt.
     */
    String D_CONTAINS_I = "d.system = i.system AND d.type IN ('directory', 'system') "
         + "AND LENGTH(i.address) > LENGTH(d.address) "
         + "AND SUBSTRING(i.address, 1, LENGTH(d.address)) = d.address "
         + "AND (SUBSTRING(i.address, LENGTH(d.address) + 1, 1) IN ('\\', '/') "
         + "     OR SUBSTRING(d.address, LENGTH(d.address), 1) IN ('\\', '/'))";

    /** Dateien mit einem Tag: selbst getaggt oder in einem getaggten Ordner (auch tiefer). */
    @Query("SELECT i FROM ImageFile i WHERE "
         + "EXISTS (SELECT t FROM ImageFile i2 JOIN i2.tags t WHERE i2 = i AND t.id = :tagId) "
         + "OR EXISTS (SELECT d FROM FileNode d JOIN d.tags dt WHERE dt.id = :tagId AND " + D_CONTAINS_I + ") "
         + "ORDER BY i.address")
    Slice<ImageFile> findByTagId(@org.springframework.data.repository.query.Param("tagId") Long tagId, Pageable pageable);

    /** Bedingung „hat keinen Tag, auch nicht über einen Ordner“ für die Varianten ohne Tags. */
    String UNTAGGED = "NOT EXISTS (SELECT t FROM ImageFile i2 JOIN i2.tags t WHERE i2 = i) "
         + "AND NOT EXISTS (SELECT d FROM FileNode d JOIN d.tags dt WHERE " + D_CONTAINS_I + ")";

    @Query("SELECT i FROM ImageFile i WHERE "
         + "(:query IS NULL OR :query = '' OR "
         + "LOWER(i.name) LIKE LOWER(CONCAT('%', :query, '%')) OR "
         + "LOWER(i.address) LIKE LOWER(CONCAT('%', :query, '%')) OR "
         + "LOWER(i.description) LIKE LOWER(CONCAT('%', :query, '%'))) AND " + UNTAGGED)
    Slice<ImageFile> findUntaggedByQuery(@org.springframework.data.repository.query.Param("query") String query, Pageable pageable);

    @Query("SELECT i FROM ImageFile i WHERE i.address LIKE CONCAT(:folderAddress, '%') AND " + UNTAGGED)
    Slice<ImageFile> findUntaggedByFolder(@org.springframework.data.repository.query.Param("folderAddress") String folderAddress, Pageable pageable);

    @Query("SELECT COUNT(i) > 0 FROM ImageFile i WHERE i.address LIKE CONCAT(:folderAddress, '%')")
    boolean hasImagesUnder(@org.springframework.data.repository.query.Param("folderAddress") String folderAddress);

    @Query("SELECT i FROM ImageFile i WHERE i.address LIKE CONCAT(:folderAddress, '%')")
    Slice<ImageFile> findByFolder(@org.springframework.data.repository.query.Param("folderAddress") String folderAddress, Pageable pageable);

    /**
     * IDs der Bilder (keine Videos, keine Musik) unter einem Ordner, auch tiefer;
     * {@code prefix} ist die Ordneradresse samt Trenner am Ende.
     */
    @Query("SELECT i.id FROM ImageFile i WHERE i.system = :system AND i.type NOT IN ('video', 'audio') "
         + "AND LENGTH(i.address) > LENGTH(:prefix) AND SUBSTRING(i.address, 1, LENGTH(:prefix)) = :prefix "
         + "ORDER BY i.address")
    List<Long> findPictureIdsUnder(@org.springframework.data.repository.query.Param("system") String system,
                                   @org.springframework.data.repository.query.Param("prefix") String prefix);
}
