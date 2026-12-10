/**
 * Category pages for search engines (/influencers/…, SEO v3.5) and their hub (/influencers). A category shows the
 * same creators as /search with the same filters, links into search for every other filter, and links to related
 * categories that have creators. Rendered on the server (routes/category.tsx, routes/categories-hub.tsx).
 */
import { Link, useParams } from 'react-router-dom';
import { NotFound } from '@/app/pages/Placeholder';
import { LuArrowRight } from 'react-icons/lu';
import { Card, EmptyState, ErrorState } from '@/components/ui';
import { CreatorCard, CreatorCardSkeleton, CreatorGrid } from '@/features/search/components/CreatorCard';
import { useCreatorSearch } from '@/features/search/hooks';
import { toApiQuery, toSearchUrl } from '@/features/search/schemas';
import {
  CATEGORY_CITIES,
  CATEGORY_ROOT,
  parseCategory,
  categoryHeading,
  categoryOfCount,
  categoryPath,
  categorySearchState,
  countOf,
  sameCategory,
  type Category,
} from '@/lib/categories';
import { NICHES, PLATFORMS } from '@/lib/catalog';
import { useDocumentTitle } from '@/lib/documentTitle';
import type { CreatorCategory } from '@/types';
import { useCreatorCategories } from '../hooks';

/** The first page of a category: the same query the search page sends for these filters. */
export const categoryQuery = (c: Category) => toApiQuery(categorySearchState(c));

/** Parents, for the breadcrumb: Influencers › Instagram › Instagram fashion influencers. */
export function categoryTrail(c: Category): Category[] {
  const trail: Category[] = [];
  if (c.platform && (c.niche || c.city)) trail.push({ platform: c.platform, niche: null, city: null });
  if (c.niche && c.city) trail.push({ platform: c.platform, niche: c.niche, city: null });
  return trail;
}

interface LinkedCategory {
  category: Category;
  creators: number;
}

type Dim = 'platform' | 'niche' | 'city';
const valueOf = (c: Category, d: Dim) => (d === 'city' ? (c.city?.name ?? null) : c[d]);

/**
 * Narrower categories (the next missing filter: niche, then city, then platform) and siblings (another value for
 * the last filter that is set), each with creators only, most creators first.
 */
export function relatedOf(c: Category, rows: CreatorCategory[]) {
  const all = rows.map((r) => ({ category: categoryOfCount(r), creators: r.creators })).filter((x): x is LinkedCategory => x.category !== null);
  const dims: Dim[] = ['platform', 'niche', 'city'];
  const byCount = (a: LinkedCategory, b: LinkedCategory) => b.creators - a.creators;
  const next: Dim | null = !c.niche ? 'niche' : !c.city ? 'city' : !c.platform ? 'platform' : null;
  const narrower = next
    ? all.filter(({ category: k }) => dims.every((d) => (d === next ? valueOf(k, d) !== null : valueOf(k, d) === valueOf(c, d))))
    : [];
  const last: Dim = c.city ? 'city' : c.niche ? 'niche' : 'platform';
  const siblings = all.filter(
    ({ category: k }) => !sameCategory(k, c) && dims.every((d) => (d === last ? valueOf(k, d) !== null : valueOf(k, d) === valueOf(c, d))),
  );
  return { narrower: narrower.sort(byCount).slice(0, 12), siblings: siblings.sort(byCount).slice(0, 12) };
}

function CategoryLinks({ title, items }: { title: string; items: LinkedCategory[] }) {
  if (items.length === 0) return null;
  return (
    <section className="category-links" aria-label={title}>
      <h2 className="category-links__title">{title}</h2>
      <ul>
        {items.map(({ category, creators }) => (
          <li key={categoryPath(category)}>
            <Link to={categoryPath(category)}>{categoryHeading(category)}</Link> <span className="muted small">({creators})</span>
          </li>
        ))}
      </ul>
    </section>
  );
}

export function CategoryPage({ category }: { category: Category }) {
  const heading = categoryHeading(category);
  useDocumentTitle(heading);
  const results = useCreatorSearch(categoryQuery(category));
  const categories = useCreatorCategories();
  const total = results.data?.totalElements ?? 0;
  const searchHref = `/search?${toSearchUrl(categorySearchState(category))}`;
  const related = categories.data ? relatedOf(category, categories.data.categories) : null;

  return (
    <div className="page category">
      <nav aria-label="Breadcrumb" className="breadcrumb">
        <ol>
          <li>
            <Link to="/">Home</Link>
          </li>
          <li>
            <Link to={CATEGORY_ROOT}>Influencers</Link>
          </li>
          {categoryTrail(category).map((t) => (
            <li key={categoryPath(t)}>
              <Link to={categoryPath(t)}>{categoryHeading(t)}</Link>
            </li>
          ))}
          <li aria-current="page">{heading}</li>
        </ol>
      </nav>
      <header className="category__head">
        <h1 className="page__title">{heading}</h1>
        <p className="category__lead">
          {results.data
            ? `${total} vetted ${total === 1 ? 'creator' : 'creators'} with prices up front. Compare followers, ratings and packages, then book with payment held in escrow until you approve the work.`
            : 'Vetted creators with prices up front. Compare followers, ratings and packages, then book with payment held in escrow until you approve the work.'}
        </p>
      </header>

      {results.isPending ? (
        <CreatorGrid busy>
          {Array.from({ length: 8 }, (_, i) => (
            <CreatorCardSkeleton key={i} />
          ))}
        </CreatorGrid>
      ) : results.isError ? (
        <ErrorState message={results.error.message} onRetry={() => void results.refetch()} />
      ) : results.data.content.length === 0 ? (
        <Card>
          <EmptyState title="No creators here yet">
            <Link to="/search" className="btn btn--secondary btn--sm">
              Browse all creators
            </Link>
          </EmptyState>
        </Card>
      ) : (
        <>
          <CreatorGrid>
            {results.data.content.map((c) => (
              <CreatorCard key={c.username} creator={c} />
            ))}
          </CreatorGrid>
          <p>
            <Link to={searchHref} className="btn btn--secondary">
              {total > results.data.content.length ? `See all ${total} in search` : 'Filter these in search'} <LuArrowRight aria-hidden />
            </Link>
          </p>
        </>
      )}

      {related && (
        <div className="category__related">
          <CategoryLinks title="Narrow down" items={related.narrower} />
          <CategoryLinks title="Related" items={related.siblings} />
        </div>
      )}
    </div>
  );
}

/** /influencers: every platform, niche and city that has creators, as links to their pages. */
export function CategoriesHubPage() {
  useDocumentTitle('Find influencers by platform, niche and city');
  const categories = useCreatorCategories();
  const rows = categories.data?.categories ?? [];
  const count = (c: Category) => countOf(rows, c);
  const groups: Array<{ title: string; items: Category[] }> = [
    { title: 'By platform', items: PLATFORMS.map((p) => ({ platform: p.value, niche: null, city: null })) },
    { title: 'By niche', items: NICHES.map((n) => ({ platform: null, niche: n.value, city: null })) },
    { title: 'By city', items: CATEGORY_CITIES.map((city) => ({ platform: null, niche: null, city })) },
  ];

  return (
    <div className="page category">
      <header className="category__head">
        <h1 className="page__title">Find influencers by platform, niche and city</h1>
        <p className="category__lead">Every creator on Webinger Collab is vetted and lists prices up front. Pick a platform, a niche or a city to see who is available.</p>
      </header>
      {categories.isPending ? (
        <div className="skeleton" style={{ height: 240 }} aria-busy="true" aria-label="Loading" />
      ) : categories.isError ? (
        <ErrorState message={categories.error.message} onRetry={() => void categories.refetch()} />
      ) : (
        groups.map((g) => {
          const items = g.items.map((c) => ({ category: c, creators: count(c) })).filter((x) => x.creators > 0);
          return (
            <CategoryLinks key={g.title} title={g.title} items={items} />
          );
        })
      )}
      <p className="small muted">
        Looking for something more specific? <Link to="/search">Search with every filter</Link> — followers, price, language, gender and age.
      </p>
    </div>
  );
}

/** A category from the address (/influencers/…), or "page not found". Used by the browser-only route table. */
export function CategoryFromUrl() {
  const category = parseCategory((useParams()['*'] ?? '').split('/'));
  return category ? <CategoryPage category={category} /> : <NotFound />;
}
