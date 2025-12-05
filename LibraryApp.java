import java.io.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * LibraryApp.java
 *
 * Single-file Java console application implementing:
 * - Users: Student, Faculty, Admin (registration + login)
 * - Admin CRUD for books
 * - Borrow / Return with datetime transaction history
 * - Student fines: first 10 days free, then ₹2 per day per book
 * - Faculty: unlimited borrow, no fines
 * - Persistence via Java serialization to files
 *
 * Compile: javac LibraryApp.java
 * Run:     java LibraryApp
 *
 * Notes:
 * - This is a simple console app meant for demonstration / small project use.
 * - Data files generated: books.dat, users.dat, txns.dat
 */

public class LibraryApp {
    // ---------- Models ----------
    static abstract class User implements Serializable {
        private static final long serialVersionUID = 1L;
        String id; // unique username/email-like id
        String name;
        String password; // plain for simplicity; in real apps, hash it
        User(String id, String name, String password) {
            this.id = id;
            this.name = name;
            this.password = password;
        }
        abstract String role();
    }

    static class Student extends User {
        private static final long serialVersionUID = 1L;
        List<String> borrowedBookIds = new ArrayList<>(); // ISBNs
        double outstandingFine = 0.0;
        Student(String id, String name, String password) {
            super(id, name, password);
        }
        @Override String role() { return "STUDENT"; }
    }

    static class Faculty extends User {
        private static final long serialVersionUID = 1L;
        List<String> borrowedBookIds = new ArrayList<>();
        Faculty(String id, String name, String password) {
            super(id, name, password);
        }
        @Override String role() { return "FACULTY"; }
    }

    static class Admin extends User {
        private static final long serialVersionUID = 1L;
        Admin(String id, String name, String password) {
            super(id, name, password);
        }
        @Override String role() { return "ADMIN"; }
    }

    static class Book implements Serializable {
        private static final long serialVersionUID = 1L;
        String isbn;
        String title;
        String author;
        int totalCopies;
        int availableCopies;

        Book(String isbn, String title, String author, int copies) {
            this.isbn = isbn;
            this.title = title;
            this.author = author;
            this.totalCopies = copies;
            this.availableCopies = copies;
        }

        @Override
        public String toString() {
            return String.format("ISBN:%s | %s by %s | Available: %d/%d", isbn, title, author, availableCopies, totalCopies);
        }
    }

    static class Transaction implements Serializable {
        private static final long serialVersionUID = 1L;
        String txnId;
        String userId;
        String bookIsbn;
        LocalDateTime borrowedAt;
        LocalDateTime returnedAt; // null if not returned
        double finePaid; // computed & recorded on return

        Transaction(String txnId, String userId, String bookIsbn, LocalDateTime borrowedAt) {
            this.txnId = txnId;
            this.userId = userId;
            this.bookIsbn = bookIsbn;
            this.borrowedAt = borrowedAt;
        }

        @Override
        public String toString() {
            DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
            return String.format("Txn:%s | User:%s | Book:%s | Borrowed:%s | Returned:%s | Fine:₹%.2f",
                    txnId, userId, bookIsbn,
                    borrowedAt.format(fmt),
                    returnedAt == null ? "NOT_RETURNED" : returnedAt.format(fmt),
                    finePaid);
        }
    }

    // ---------- Library service: manages data, persistence, operations ----------
    static class LibraryService {
        Map<String, Book> books = new HashMap<>(); // isbn -> book
        Map<String, User> users = new HashMap<>(); // id -> user
        List<Transaction> txns = new ArrayList<>();

        // persistence files
        final String BOOKS_FILE = "books.dat";
        final String USERS_FILE = "users.dat";
        final String TXNS_FILE  = "txns.dat";

        // fine policy
        final int FREE_DAYS = 10;
        final double FINE_PER_DAY = 2.0;

        LibraryService() {
            load();
            // ensure an admin exists
            if (!users.values().stream().anyMatch(u -> u instanceof Admin)) {
                Admin admin = new Admin("admin", "Default Admin", "admin123");
                users.put(admin.id, admin);
                saveUsers();
            }
        }

        // ---------- persistence ----------
        void saveAll() { saveBooks(); saveUsers(); saveTxns(); }
        void saveBooks() { saveObject(BOOKS_FILE, books); }
        void saveUsers() { saveObject(USERS_FILE, users); }
        void saveTxns()  { saveObject(TXNS_FILE, txns); }

        @SuppressWarnings("unchecked")
        void load() {
            Object b = loadObject(BOOKS_FILE);
            if (b != null) books = (Map<String, Book>) b;
            Object u = loadObject(USERS_FILE);
            if (u != null) users = (Map<String, User>) u;
            Object t = loadObject(TXNS_FILE);
            if (t != null) txns = (List<Transaction>) t;
        }

        void saveObject(String file, Object obj) {
            try (ObjectOutputStream oos = new ObjectOutputStream(new FileOutputStream(file))) {
                oos.writeObject(obj);
            } catch (IOException e) {
                System.out.println("Error saving " + file + ": " + e.getMessage());
            }
        }

        Object loadObject(String file) {
            File f = new File(file);
            if (!f.exists()) return null;
            try (ObjectInputStream ois = new ObjectInputStream(new FileInputStream(file))) {
                return ois.readObject();
            } catch (Exception e) {
                System.out.println("Error loading " + file + ": " + e.getMessage());
                return null;
            }
        }

        // ---------- user management ----------
        boolean registerStudent(String id, String name, String pass) {
            if (users.containsKey(id)) return false;
            users.put(id, new Student(id, name, pass));
            saveUsers();
            return true;
        }

        boolean registerFaculty(String id, String name, String pass) {
            if (users.containsKey(id)) return false;
            users.put(id, new Faculty(id, name, pass));
            saveUsers();
            return true;
        }

        User login(String id, String pass) {
            User u = users.get(id);
            if (u != null && u.password.equals(pass)) return u;
            return null;
        }

        // ---------- admin (book CRUD) ----------
        boolean addBook(String isbn, String title, String author, int copies) {
            if (books.containsKey(isbn)) return false;
            Book b = new Book(isbn, title, author, copies);
            books.put(isbn, b);
            saveBooks();
            return true;
        }

        boolean updateBook(String isbn, String title, String author, int copies) {
            Book b = books.get(isbn);
            if (b == null) return false;
            b.title = title;
            b.author = author;
            // adjust copies while maintaining availableCopies relative to total change
            int diff = copies - b.totalCopies;
            b.totalCopies = copies;
            b.availableCopies += diff;
            if (b.availableCopies < 0) b.availableCopies = 0;
            saveBooks();
            return true;
        }

        boolean deleteBook(String isbn) {
            if (!books.containsKey(isbn)) return false;
            books.remove(isbn);
            saveBooks();
            return true;
        }

        boolean replaceBook(String oldIsbn, Book newBook) {
            // delete old, add new (preserves nothing)
            books.remove(oldIsbn);
            books.put(newBook.isbn, newBook);
            saveBooks();
            return true;
        }

        // ---------- searching & listing ----------
        List<Book> searchBooks(String q) {
            String qq = q.toLowerCase();
            List<Book> res = new ArrayList<>();
            for (Book b : books.values()) {
                if (b.title.toLowerCase().contains(qq) ||
                    b.author.toLowerCase().contains(qq) ||
                    b.isbn.toLowerCase().contains(qq)) {
                    res.add(b);
                }
            }
            return res;
        }

        List<Book> listAvailableBooks() {
            List<Book> res = new ArrayList<>();
            for (Book b : books.values()) if (b.availableCopies > 0) res.add(b);
            res.sort(Comparator.comparing(b -> b.title));
            return res;
        }

        // ---------- borrowing & returning ----------
        synchronized String borrowBook(String userId, String isbn) {
            User u = users.get(userId);
            Book b = books.get(isbn);
            if (u == null) return "User not found.";
            if (b == null) return "Book not found.";
            if (b.availableCopies <= 0) return "No copies available right now.";

            // For Student and Faculty borrowing is allowed; faculty has no limit by problem statement.
            // No per-user limit specified for student, so allow borrowing as long as copy exists.
            b.availableCopies -= 1;
            String txnId = UUID.randomUUID().toString();
            Transaction tx = new Transaction(txnId, userId, isbn, LocalDateTime.now());
            txns.add(tx);
            if (u instanceof Student) {
                Student s = (Student) u;
                s.borrowedBookIds.add(isbn);
                saveUsers();
            } else if (u instanceof Faculty) {
                Faculty f = (Faculty) u;
                f.borrowedBookIds.add(isbn);
                saveUsers();
            }
            saveBooks();
            saveTxns();
            return "Borrowed successfully. Transaction ID: " + txnId;
        }

        synchronized String returnBook(String userId, String isbn) {
            User u = users.get(userId);
            Book b = books.get(isbn);
            if (u == null) return "User not found.";
            if (b == null) return "Book not found.";

            // find outstanding transaction by user+isbn with returnedAt == null
            Transaction target = null;
            for (int i = txns.size() - 1; i >= 0; --i) {
                Transaction t = txns.get(i);
                if (t.userId.equals(userId) && t.bookIsbn.equals(isbn) && t.returnedAt == null) {
                    target = t;
                    break;
                }
            }
            if (target == null) return "No active borrow transaction found for this user & book.";

            target.returnedAt = LocalDateTime.now();
            double fine = computeFineForTransaction(u, target);
            target.finePaid = fine;

            // update book copies
            b.availableCopies += 1;
            // update user's borrowed list & student outstanding fine
            if (u instanceof Student) {
                Student s = (Student) u;
                s.borrowedBookIds.remove(isbn);
                if (fine > 0) {
                    s.outstandingFine += fine; // recorded; can be "paid" separately if wanted
                }
                saveUsers();
            } else if (u instanceof Faculty) {
                Faculty f = (Faculty) u;
                f.borrowedBookIds.remove(isbn);
                saveUsers();
            }

            saveBooks();
            saveTxns();

            if (fine > 0) {
                return String.format("Book returned. Fine for this return: ₹%.2f (added to outstanding).", fine);
            } else {
                return "Book returned. No fine.";
            }
        }

        double computeFineForTransaction(User u, Transaction t) {
            if (u instanceof Faculty) return 0.0;
            // student fine policy
            LocalDate borrowDate = t.borrowedAt.toLocalDate();
            LocalDate returnDate = t.returnedAt.toLocalDate();
            long days = Duration.between(borrowDate.atStartOfDay(), returnDate.atStartOfDay()).toDays();
            if (days <= FREE_DAYS) return 0.0;
            long extra = days - FREE_DAYS;
            return extra * FINE_PER_DAY;
        }

        // view transaction history for a user
        List<Transaction> getUserTransactions(String userId) {
            List<Transaction> res = new ArrayList<>();
            for (Transaction t : txns) if (t.userId.equals(userId)) res.add(t);
            res.sort(Comparator.comparing(tx -> tx.borrowedAt));
            return res;
        }

        // admin view all transactions
        List<Transaction> getAllTransactions() {
            return new ArrayList<>(txns);
        }
    }

    // ---------- Console UI ----------
    static class ConsoleUI {
        Scanner sc = new Scanner(System.in);
        LibraryService svc = new LibraryService();

        void start() {
            System.out.println("Welcome to the Library System");
            while (true) {
                System.out.println("\nMain Menu:");
                System.out.println("1) Register (Student/Faculty)");
                System.out.println("2) Login");
                System.out.println("3) Exit");
                System.out.print("Choose: ");
                String ch = sc.nextLine().trim();
                switch (ch) {
                    case "1": registerMenu(); break;
                    case "2": loginMenu(); break;
                    case "3": svc.saveAll(); System.out.println("Goodbye!"); return;
                    default: System.out.println("Invalid choice.");
                }
            }
        }

        void registerMenu() {
            System.out.print("Register as (1) Student or (2) Faculty: ");
            String t = sc.nextLine().trim();
            System.out.print("Enter unique id (username/email): ");
            String id = sc.nextLine().trim();
            System.out.print("Enter full name: ");
            String name = sc.nextLine().trim();
            System.out.print("Enter password: ");
            String pass = sc.nextLine().trim();
            boolean ok = false;
            if (t.equals("1")) ok = svc.registerStudent(id, name, pass);
            else if (t.equals("2")) ok = svc.registerFaculty(id, name, pass);
            else { System.out.println("Invalid type."); return; }
            if (ok) System.out.println("Registered successfully. You can now login.");
            else System.out.println("Registration failed - id may already exist.");
        }

        void loginMenu() {
            System.out.print("Enter id: ");
            String id = sc.nextLine().trim();
            System.out.print("Enter password: ");
            String pass = sc.nextLine().trim();
            User u = svc.login(id, pass);
            if (u == null) { System.out.println("Login failed."); return; }
            System.out.println("Welcome, " + u.name + " (" + u.role() + ")");
            if (u instanceof Admin) adminMenu((Admin) u);
            else if (u instanceof Student) studentMenu((Student) u);
            else if (u instanceof Faculty) facultyMenu((Faculty) u);
        }

        void adminMenu(Admin a) {
            while (true) {
                System.out.println("\nAdmin Menu:");
                System.out.println("1) Add Book");
                System.out.println("2) Edit Book");
                System.out.println("3) Delete Book");
                System.out.println("4) Replace Book (swap ISBN)");
                System.out.println("5) List All Books");
                System.out.println("6) View All Transactions");
                System.out.println("7) Logout");
                System.out.print("Choose: ");
                String ch = sc.nextLine().trim();
                switch (ch) {
                    case "1": adminAddBook(); break;
                    case "2": adminEditBook(); break;
                    case "3": adminDeleteBook(); break;
                    case "4": adminReplaceBook(); break;
                    case "5": adminListBooks(); break;
                    case "6": adminViewTxns(); break;
                    case "7": svc.saveAll(); return;
                    default: System.out.println("Invalid");
                }
            }
        }

        void adminAddBook() {
            System.out.print("ISBN: "); String isbn = sc.nextLine().trim();
            System.out.print("Title: "); String title = sc.nextLine().trim();
            System.out.print("Author: "); String author = sc.nextLine().trim();
            System.out.print("Copies: "); int copies = Integer.parseInt(sc.nextLine().trim());
            boolean ok = svc.addBook(isbn, title, author, copies);
            System.out.println(ok ? "Added." : "Failed - ISBN exists.");
        }

        void adminEditBook() {
            System.out.print("ISBN to edit: "); String isbn = sc.nextLine().trim();
            System.out.print("New title: "); String title = sc.nextLine().trim();
            System.out.print("New author: "); String author = sc.nextLine().trim();
            System.out.print("New total copies: "); int copies = Integer.parseInt(sc.nextLine().trim());
            boolean ok = svc.updateBook(isbn, title, author, copies);
            System.out.println(ok ? "Updated." : "Failed - ISBN not found.");
        }

        void adminDeleteBook() {
            System.out.print("ISBN to delete: "); String isbn = sc.nextLine().trim();
            boolean ok = svc.deleteBook(isbn);
            System.out.println(ok ? "Deleted." : "Failed - ISBN not found.");
        }

        void adminReplaceBook() {
            System.out.print("Old ISBN to replace: "); String oldIsbn = sc.nextLine().trim();
            System.out.print("New ISBN: "); String isbn = sc.nextLine().trim();
            System.out.print("New title: "); String title = sc.nextLine().trim();
            System.out.print("New author: "); String author = sc.nextLine().trim();
            System.out.print("Copies: "); int copies = Integer.parseInt(sc.nextLine().trim());
            Book nb = new Book(isbn, title, author, copies);
            boolean ok = svc.replaceBook(oldIsbn, nb);
            System.out.println("Replaced.");
        }

        void adminListBooks() {
            if (svc.books.isEmpty()) { System.out.println("No books."); return; }
            for (Book b : svc.books.values()) System.out.println(b);
        }

        void adminViewTxns() {
            List<Transaction> all = svc.getAllTransactions();
            if (all.isEmpty()) { System.out.println("No transactions."); return; }
            for (Transaction t : all) System.out.println(t);
        }

        void studentMenu(Student s) {
            while (true) {
                System.out.println("\nStudent Menu:");
                System.out.println("1) List Available Books");
                System.out.println("2) Search Books");
                System.out.println("3) Borrow Book");
                System.out.println("4) Return Book");
                System.out.println("5) My Transactions");
                System.out.println("6) Check Outstanding Fine");
                System.out.println("7) Logout");
                System.out.print("Choose: ");
                String ch = sc.nextLine().trim();
                switch (ch) {
                    case "1": listAvailable(); break;
                    case "2": searchBooks(); break;
                    case "3": borrow(s.id); break;
                    case "4": ret(s.id); break;
                    case "5": showUserTxns(s.id); break;
                    case "6": System.out.printf("Outstanding Fine: ₹%.2f%n", s.outstandingFine); break;
                    case "7": svc.saveAll(); return;
                    default: System.out.println("Invalid.");
                }
            }
        }

        void facultyMenu(Faculty f) {
            while (true) {
                System.out.println("\nFaculty Menu:");
                System.out.println("1) List Available Books");
                System.out.println("2) Search Books");
                System.out.println("3) Borrow Book");
                System.out.println("4) Return Book");
                System.out.println("5) My Transactions");
                System.out.println("6) Logout");
                System.out.print("Choose: ");
                String ch = sc.nextLine().trim();
                switch (ch) {
                    case "1": listAvailable(); break;
                    case "2": searchBooks(); break;
                    case "3": borrow(f.id); break;
                    case "4": ret(f.id); break;
                    case "5": showUserTxns(f.id); break;
                    case "6": svc.saveAll(); return;
                    default: System.out.println("Invalid.");
                }
            }
        }

        void listAvailable() {
            List<Book> list = svc.listAvailableBooks();
            if (list.isEmpty()) { System.out.println("No books available."); return; }
            for (Book b : list) System.out.println(b);
        }

        void searchBooks() {
            System.out.print("Search query (title/author/isbn): ");
            String q = sc.nextLine().trim();
            List<Book> res = svc.searchBooks(q);
            if (res.isEmpty()) System.out.println("No results.");
            else for (Book b : res) System.out.println(b);
        }

        void borrow(String userId) {
            System.out.print("Enter ISBN to borrow: ");
            String isbn = sc.nextLine().trim();
            String msg = svc.borrowBook(userId, isbn);
            System.out.println(msg);
        }

        void ret(String userId) {
            System.out.print("Enter ISBN to return: ");
            String isbn = sc.nextLine().trim();
            String msg = svc.returnBook(userId, isbn);
            System.out.println(msg);
        }

        void showUserTxns(String userId) {
            List<Transaction> list = svc.getUserTransactions(userId);
            if (list.isEmpty()) { System.out.println("No transactions."); return; }
            for (Transaction t : list) System.out.println(t);
        }
    }

    // ---------- main ----------
    public static void main(String[] args) {
        ConsoleUI ui = new ConsoleUI();
        ui.start();
    }
}
