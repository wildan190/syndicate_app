defmodule SyndicCore.Feed do
  @moduledoc """
  Private Feed for accepted contacts, backed by feed_projections read-model.
  """

  import Ecto.Query
  alias Ecto.Multi
  alias SyndicCore.Repo
  alias SyndicCore.Accounts.User
  alias SyndicCore.Events.{Outbox, Types}
  alias SyndicCore.Feed.{Like, Post, Projection}
  alias SyndicCore.Pin

  def publish_post(%User{} = author, attrs) do
    accepted_ids = MapSet.new([author.id | Pin.accepted_contact_ids(author.id)])
    mentions = accepted_mentions(get(attrs, "mentions", []), accepted_ids)

    post_attrs =
      attrs
      |> Map.put("author_id", author.id)
      |> Map.put("mentions", mentions)
      |> Map.put("content", normalize_text(get(attrs, "content", "")))

    result =
      Multi.new()
      |> Multi.insert(:post, Post.changeset(%Post{}, post_attrs))
      |> Outbox.append(:feed_published, fn %{post: post} ->
        %{
          event_type: Types.feed_published(),
          aggregate_type: "feed",
          aggregate_id: post.id,
          actor_id: author.id,
          payload: %{
            post_id: post.id,
            author_id: author.id,
            author_pin: author.pin,
            author_display_name: author.display_name,
            content: post.content,
            media_url: post.media_url,
            media_type: post.media_type,
            location: post.location,
            mentions: post.mentions,
            published_at: post.inserted_at
          }
        }
      end)
      |> Repo.transaction()

    case result do
      {:ok, %{post: post}} ->
        Outbox.notify_relay()
        {:ok, post}

      {:error, :post, changeset, _} ->
        {:error, changeset}

      {:error, _step, reason, _} ->
        {:error, reason}
    end
  end

  def list_feed(%User{id: viewer_id}) do
    projections =
      from(p in Projection,
        where: p.viewer_id == ^viewer_id,
        order_by: [desc: p.published_at],
        limit: 50
      )
      |> Repo.all()

    post_ids = Enum.map(projections, & &1.post_id)
    author_ids = projections |> Enum.map(& &1.author_id) |> Enum.uniq()

    author_avatars =
      from(u in User,
        where: u.id in ^author_ids,
        select: {u.id, u.avatar_url}
      )
      |> Repo.all()
      |> Map.new()

    like_counts =
      from(l in Like,
        where: l.post_id in ^post_ids,
        group_by: l.post_id,
        select: {l.post_id, count(l.id)}
      )
      |> Repo.all()
      |> Map.new()

    liked_by_me =
      from(l in Like,
        where: l.post_id in ^post_ids and l.user_id == ^viewer_id,
        select: l.post_id
      )
      |> Repo.all()
      |> MapSet.new()

    Enum.map(projections, fn item ->
      %{
        id: item.post_id,
        author_id: item.author_id,
        author_pin: item.author_pin,
        author_display_name: item.author_display_name,
        author_avatar_url: Map.get(author_avatars, item.author_id),
        content: item.content,
        media_url: item.media_url,
        media_type: item.media_type,
        location: item.location,
        mentions: item.mentions,
        published_at: item.published_at,
        likes_count: Map.get(like_counts, item.post_id, 0),
        liked_by_me: MapSet.member?(liked_by_me, item.post_id)
      }
    end)
  end

  def toggle_like(%User{id: user_id}, post_id) do
    case Repo.get(Post, post_id) do
      nil ->
        {:error, :not_found}

      %Post{} ->
        case Repo.get_by(Like, post_id: post_id, user_id: user_id) do
          nil ->
            %Like{}
            |> Like.changeset(%{post_id: post_id, user_id: user_id})
            |> Repo.insert()

            {:ok, %{liked: true, likes_count: count_likes(post_id)}}

          %Like{} = existing ->
            Repo.delete(existing)
            {:ok, %{liked: false, likes_count: count_likes(post_id)}}
        end
    end
  end

  defp count_likes(post_id) do
    from(l in Like, where: l.post_id == ^post_id, select: count(l.id))
    |> Repo.one() || 0
  end

  defp accepted_mentions(ids, accepted_ids) when is_list(ids) do
    ids
    |> Enum.filter(&(is_binary(&1) and MapSet.member?(accepted_ids, &1)))
    |> Enum.uniq()
  end

  defp accepted_mentions(_, _), do: []

  defp normalize_text(text) when is_binary(text),
    do: text |> String.trim() |> String.slice(0, 250)

  defp normalize_text(_), do: ""

  defp get(map, key, default) when is_map(map) do
    case Map.fetch(map, key) do
      {:ok, value} ->
        value

      :error ->
        map
        |> Enum.find_value(default, fn
          {atom_key, value} when is_atom(atom_key) ->
            if Atom.to_string(atom_key) == key, do: value

          _ ->
            nil
        end)
    end
  end
end
