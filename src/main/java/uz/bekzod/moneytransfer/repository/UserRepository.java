package uz.bekzod.moneytransfer.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import uz.bekzod.moneytransfer.entity.User;

public interface UserRepository extends JpaRepository<User, Long> {
}
