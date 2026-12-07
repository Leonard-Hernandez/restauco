package com.lsoftware.restauco.usecase.menu;

import com.lsoftware.restauco.entity.menu.model.Category;
import com.lsoftware.restauco.usecase.menu.dto.MenuView;
import com.lsoftware.restauco.usecase.menu.dto.Product;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * What the restaurant sells, so whoever records a sale (an assistant reading a WhatsApp message)
 * resolves names to real products instead of guessing. Only the published menu counts.
 */
@Component
@RequiredArgsConstructor
public class FindProductsUseCase {

    static final int MAX_RESULTS = 25;

    private final GetMenuUseCase menu;

    /** The published menu in menu order, optionally one category (by name) or only what can be sold now. */
    @Transactional(readOnly = true)
    public List<Product> list(String category, boolean onlyAvailable) {
        String wanted = category == null || category.isBlank() ? null : normalize(category);
        return products().stream()
                .filter(p -> wanted == null || normalize(p.category()).equals(wanted))
                .filter(p -> !onlyAvailable || p.available())
                .toList();
    }

    /**
     * Products whose name has every word of the query, ignoring accents, case and a plural "s":
     * "empanadas carne" finds "Empanada de carne". Names starting with the query come first.
     */
    @Transactional(readOnly = true)
    public List<Product> find(String query, int limit) {
        if (query == null || query.isBlank()) return List.of();
        String q = normalize(query);
        List<String> words = Arrays.stream(q.split(" ")).filter(w -> !w.isEmpty()).toList();
        // Only emoji or punctuation: nothing to match on, so nothing is found
        if (words.isEmpty()) return List.of();
        return products().stream()
                .filter(p -> words.stream().allMatch(w -> contains(normalize(p.dish().name()), w)))
                .sorted(Comparator.comparing((Product p) -> !normalize(p.dish().name()).startsWith(q)))
                .limit(Math.clamp(limit, 1, MAX_RESULTS))
                .toList();
    }

    private List<Product> products() {
        MenuView view = menu.published();
        Map<Long, Category> categories = view.categories().stream()
                .collect(Collectors.toMap(Category::id, Function.identity()));
        return view.dishes().stream()
                .map(d -> new Product(d, categories.containsKey(d.categoryId()) ? categories.get(d.categoryId()).name() : null))
                .toList();
    }

    private static boolean contains(String name, String word) {
        if (name.contains(word)) return true;
        if (word.length() > 3 && word.endsWith("es") && name.contains(word.substring(0, word.length() - 2))) return true;
        return word.length() > 2 && word.endsWith("s") && name.contains(word.substring(0, word.length() - 1));
    }

    static String normalize(String text) {
        if (text == null) return "";
        String plain = Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return plain.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").strip();
    }
}
