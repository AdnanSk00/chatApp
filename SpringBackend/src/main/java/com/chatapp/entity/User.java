package com.chatapp.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.DynamicInsert;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "users")
@DynamicInsert
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    private Integer id;

    @Column(name = "fullname", nullable = false, columnDefinition = "text")
    private String fullName;

    @Column(name = "email", nullable = false, unique = true, columnDefinition = "text")
    private String email;

    @JsonIgnore
    @Column(name = "password", nullable = false, columnDefinition = "text")
    private String password;

    @Column(name = "profilepic", columnDefinition = "text")
    private String profilePic;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "archived_chats", columnDefinition = "jsonb")
    private List<Integer> archivedChats = new ArrayList<>();

    @Column(name = "createdat", columnDefinition = "timestamp")
    private LocalDateTime createdAt;

    @Column(name = "updatedat", columnDefinition = "timestamp")
    private LocalDateTime updatedAt;

    public User() {
    }

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getProfilePic() {
        return profilePic;
    }

    public void setProfilePic(String profilePic) {
        this.profilePic = profilePic;
    }

    public List<Integer> getArchivedChats() {
        return archivedChats;
    }

    public void setArchivedChats(List<Integer> archivedChats) {
        this.archivedChats = archivedChats;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
