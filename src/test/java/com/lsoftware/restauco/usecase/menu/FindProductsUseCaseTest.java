package com.lsoftware.restauco.usecase.menu;

import com.lsoftware.restauco.entity.menu.model.Category;
import com.lsoftware.restauco.entity.menu.model.Dish;
import com.lsoftware.restauco.usecase.menu.dto.MenuView;
import com.lsoftware.restauco.usecase.menu.dto.Product;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class FindProductsUseCaseTest {

    private final GetMenuUseCase menu = mock(GetMenuUseCase.class);
    private final FindProductsUseCase useCase = new FindProductsUseCase(menu);

    @BeforeEach
    void setUp() {
        List<Category> categories = List.of(category(1L, "Empanadas"), category(2L, "Bebidas"));
        List<Dish> dishes = List.of(
                dish(1L, 1L, "Empanada de carne", true),
                dish(2L, 1L, "Empanada de pollo", true),
                dish(3L, 2L, "Coca-Cola 400ml", true),
                dish(4L, 2L, "Limonada de coco", false),
                dish(5L, 2L, "Café", true));
        // published() already leaves out hidden dishes and categories
        when(menu.published()).thenReturn(new MenuView(categories, dishes, List.of(), List.of()));
    }

    @Test
    void ignoresAccentsAndCase() {
        assertThat(names(useCase.find("CAFE", 10))).containsExactly("Café");
        assertThat(names(useCase.find("coca", 10))).containsExactly("Coca-Cola 400ml");
    }

    @Test
    void returnsEveryMatchSoTheCallerCanAsk() {
        assertThat(names(useCase.find("empanada", 10))).containsExactly("Empanada de carne", "Empanada de pollo");
    }

    @Test
    void matchesPluralsAndEveryWord() {
        assertThat(names(useCase.find("empanadas carne", 10))).containsExactly("Empanada de carne");
    }

    @Test
    void namesThatStartWithTheQueryComeFirst() {
        assertThat(names(useCase.find("co", 10))).startsWith("Coca-Cola 400ml");
    }

    @Test
    void reportsSoldOutProductsInsteadOfHidingThem() {
        Product limonada = useCase.find("limonada", 10).getFirst();
        assertThat(limonada.available()).isFalse();
        assertThat(limonada.category()).isEqualTo("Bebidas");
    }

    @Test
    void noMatchIsAnEmptyList() {
        assertThat(useCase.find("hamburguesa", 10)).isEmpty();
        assertThat(useCase.find("  ", 10)).isEmpty();
        // An emoji or punctuation from a chat has no words: it must not match the whole menu
        assertThat(useCase.find("\uD83C\uDF55", 10)).isEmpty();
        assertThat(useCase.find("?!", 10)).isEmpty();
    }

    @Test
    void listsTheWholeCatalogOrOnlyWhatCanBeSold() {
        assertThat(useCase.list(null, false)).hasSize(5);
        assertThat(names(useCase.list(null, true))).doesNotContain("Limonada de coco");
        assertThat(names(useCase.list("bebidas", false))).containsExactly("Coca-Cola 400ml", "Limonada de coco", "Café");
    }

    private static List<String> names(List<Product> products) {
        return products.stream().map(p -> p.dish().name()).toList();
    }

    private static Category category(Long id, String name) {
        return new Category(id, name, null, (int) (long) id, true);
    }

    private static Dish dish(Long id, Long categoryId, String name, boolean available) {
        return new Dish(id, categoryId, name, null, 5000, null, available, true, (int) (long) id,
                List.of(), List.of(), List.of());
    }
}
