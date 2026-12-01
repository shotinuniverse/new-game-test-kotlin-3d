package game.server.entities

import jakarta.persistence.*

@Entity
@Table(name = "player_skills")
data class PlayerSkill(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0,
    @Column(name = "player_id", nullable = false) val playerId: Long,
    @Column(name = "skill_id", nullable = false) val skillId: Long,
    @Column(nullable = false) var level: Int = 1,
    @Column(nullable = false) var xp: Int = 0,
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "player_id", insertable = false, updatable = false) val player: Player? = null,
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "skill_id", insertable = false, updatable = false) val skill: Skill? = null
)
