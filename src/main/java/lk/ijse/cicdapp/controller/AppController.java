package lk.ijse.cicdapp.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/app")
public class AppController {

    @GetMapping
    public ResponseEntity<?> get(){
        return new ResponseEntity<>(
                "Java Spring Application Running...",
                HttpStatus.OK
        );
    }

    @PostMapping("/kill")
    public ResponseEntity<?> killApplication(){
        new Thread(()->{
            try {
                Thread.sleep(3000);
                System.out.println("Killing application...");
                System.exit(0);
            } catch (InterruptedException e) {
                e.printStackTrace();
            }
        }).start();

        return new ResponseEntity<>(
                "Application Killed successfully...",
                HttpStatus.OK
        );
    }
}
