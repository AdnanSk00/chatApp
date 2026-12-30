package com.chatapp.repository;

import com.chatapp.entity.Message;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MessageRepository extends JpaRepository<Message, Integer> {

    @Query(value = """
            WITH conversation_messages AS (
                SELECT receiverid AS partner_id, createdat
                FROM messages
                WHERE senderid = :userId AND receiverid <> :userId
                UNION ALL
                SELECT senderid AS partner_id, createdat
                FROM messages
                WHERE receiverid = :userId AND senderid <> :userId
            )
            SELECT partner_id
            FROM conversation_messages
            GROUP BY partner_id
            ORDER BY MAX(createdat) DESC NULLS LAST, partner_id ASC
            """, nativeQuery = true)
    List<Integer> findChatPartnerIdsByUserIdOrderByLatestMessageDesc(@Param("userId") Integer userId);

    @Query("""
            select m from Message m
            where (m.sender.id = :userId and m.receiver.id = :receiverId)
               or (m.sender.id = :receiverId and m.receiver.id = :userId)
            order by m.createdAt desc nulls last, m.id desc
            """)
    List<Message> findConversationMessages(
            @Param("userId") Integer userId,
            @Param("receiverId") Integer receiverId,
            Pageable pageable);
}
