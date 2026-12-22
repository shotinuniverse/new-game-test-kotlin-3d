package game.server.repositories

import game.server.entities.*
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.ZonedDateTime

@Repository
interface ItemRepository : JpaRepository<Item, Long>

@Repository
interface PurchaseRequestRepository : JpaRepository<PurchaseRequest, PurchaseRequestKey>

@Repository
interface InventoryRepository : JpaRepository<Inventory, Long> {
    fun findByPlayerId(playerId: Long): List<Inventory>
    fun findByPlayerIdAndSlot(playerId: Long, slot: Int): List<Inventory>
    @Modifying
    @Transactional
    @Query("UPDATE Inventory i SET i.durability = :durability WHERE i.id = :id")
    fun updateDurability(@Param("id") id: Long, @Param("durability") durability: Int): Int
}

@Repository
interface SkillRepository : JpaRepository<Skill, Long>

@Repository
interface PlayerSkillRepository : JpaRepository<PlayerSkill, Long> {
    fun findByPlayerId(playerId: Long): List<PlayerSkill>
    fun findByPlayerIdAndSkillId(playerId: Long, skillId: Long): PlayerSkill?
}

@Repository
interface BattleRepository : JpaRepository<Battle, Long> {
    fun findByAttackerIdOrderByCreatedAtDesc(playerId: Long): List<Battle>
    fun findByDefenderIdOrderByCreatedAtDesc(playerId: Long): List<Battle>
    @Query("SELECT COUNT(b) FROM Battle b WHERE b.attackerId = :id AND b.result = 'win'")
    fun countWins(@Param("id") playerId: Long): Long
    @Query("SELECT COUNT(b) FROM Battle b WHERE b.attackerId = :id AND b.result = 'loss'")
    fun countLosses(@Param("id") playerId: Long): Long
}

@Repository
interface MovementLogRepository : JpaRepository<MovementLog, Long> {
    @Query("SELECT m FROM MovementLog m WHERE m.playerId = :playerId ORDER BY m.createdAt DESC")
    fun findByPlayerIdOrderByCreatedAtDesc(@Param("playerId") playerId: Long, limit: Int): List<MovementLog>
    /** Массово удаляет записи старше [dateTime]; возвращает число удалённых строк. */
    @Modifying
    @Transactional
    @Query("DELETE FROM MovementLog WHERE createdAt < :dateTime")
    fun deleteByCreatedAtBefore(@Param("dateTime") dateTime: ZonedDateTime): Int
}
