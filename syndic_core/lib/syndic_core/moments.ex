defmodule SyndicCore.Moments do
  @moduledoc "Private 24-hour Moments for a user and their accepted contacts."

  import Ecto.Query
  alias SyndicCore.Repo
  alias SyndicCore.Accounts.User
  alias SyndicCore.Pin
  alias SyndicCore.Moments.{Story, View}

  @story_lifetime_seconds 24 * 60 * 60

  def publish(%User{} = author, attrs) when is_map(attrs) do
    now = DateTime.utc_now() |> DateTime.truncate(:microsecond)
    accepted_ids = MapSet.new([author.id | Pin.accepted_contact_ids(author.id)])
    mentions = accepted_mentions(attrs, accepted_ids)

    story_attrs = %{
      "author_id" => author.id,
      "content" => get(attrs, "content", "") |> normalize_text(),
      "media_url" => get(attrs, "media_url"),
      "media_type" => get(attrs, "media_type"),
      "location" => normalize_location(get(attrs, "location")),
      "mentions" => mentions,
      "expires_at" => DateTime.add(now, @story_lifetime_seconds, :second)
    }

    %Story{}
    |> Story.changeset(story_attrs)
    |> Repo.insert()
  end

  def list(%User{id: viewer_id}) do
    visible_ids = [viewer_id | Pin.accepted_contact_ids(viewer_id)]
    now = DateTime.utc_now()

    stories =
      from(s in Story,
        join: author in User,
        on: author.id == s.author_id,
        where: s.author_id in ^visible_ids and s.expires_at > ^now,
        order_by: [asc: s.inserted_at],
        select: {s, author}
      )
      |> Repo.all()

    story_ids = Enum.map(stories, fn {story, _author} -> story.id end)

    viewed_ids =
      from(v in View,
        where: v.viewer_id == ^viewer_id and v.moment_id in ^story_ids,
        select: v.moment_id
      )
      |> Repo.all()
      |> MapSet.new()

    view_counts =
      from(v in View,
        where: v.moment_id in ^story_ids,
        group_by: v.moment_id,
        select: {v.moment_id, count(v.id)}
      )
      |> Repo.all()
      |> Map.new()

    stories
    |> Enum.group_by(fn {story, _author} -> story.author_id end)
    |> Enum.map(fn {author_id, author_stories} ->
      {_first_story, author} = hd(author_stories)

      items =
        Enum.map(author_stories, fn {story, _} ->
          story_json(
            story,
            MapSet.member?(viewed_ids, story.id),
            Map.get(view_counts, story.id, 0)
          )
        end)

      %{
        author: user_json(author),
        stories: items,
        unseen_count:
          Enum.count(author_stories, fn {story, _} -> not MapSet.member?(viewed_ids, story.id) end),
        latest_at: author_stories |> List.last() |> elem(0) |> Map.fetch!(:inserted_at),
        is_me: author_id == viewer_id
      }
    end)
    |> Enum.sort_by(fn item ->
      {if(item.is_me, do: 0, else: 1), DateTime.to_unix(item.latest_at, :microsecond) * -1}
    end)
  end

  def mark_viewed(%User{id: viewer_id} = viewer, moment_id) do
    case Repo.get(Story, moment_id) do
      nil ->
        {:error, :not_found}

      %Story{author_id: author_id} = story ->
        cond do
          DateTime.compare(story.expires_at, DateTime.utc_now()) != :gt ->
            {:error, :not_found}

          author_id != viewer_id and not Pin.accepted?(viewer_id, author_id) ->
            {:error, :forbidden}

          true ->
            %View{}
            |> Ecto.Changeset.change(moment_id: story.id, viewer_id: viewer.id)
            |> Repo.insert(on_conflict: :nothing, conflict_target: [:moment_id, :viewer_id])

            {:ok, %{moment_id: story.id, viewed_by_me: true, views_count: count_views(story.id)}}
        end
    end
  end

  def list_viewers(%User{id: user_id}, moment_id) do
    case Repo.get(Story, moment_id) do
      nil ->
        {:error, :not_found}

      %Story{author_id: author_id} when author_id != user_id ->
        {:error, :forbidden}

      %Story{expires_at: expires_at} = story ->
        if DateTime.compare(expires_at, DateTime.utc_now()) != :gt do
          {:error, :not_found}
        else
          viewers =
            from(v in View,
              join: user in User,
              on: user.id == v.viewer_id,
              where: v.moment_id == ^story.id,
              order_by: [asc: v.inserted_at],
              select: {user.id, user.pin, user.display_name, user.avatar_url, v.inserted_at}
            )
            |> Repo.all()
            |> Enum.map(fn {id, pin, display_name, avatar_url, viewed_at} ->
              %{
                user: %{id: id, pin: pin, display_name: display_name, avatar_url: avatar_url},
                viewed_at: viewed_at
              }
            end)

          {:ok, %{moment_id: story.id, views_count: length(viewers), viewers: viewers}}
        end
    end
  end

  def delete(%User{id: user_id}, moment_id) do
    case Repo.get(Story, moment_id) do
      nil ->
        {:error, :not_found}

      %Story{author_id: author_id} when author_id != user_id ->
        {:error, :forbidden}

      %Story{} = story ->
        Repo.delete(story)
    end
  end

  defp story_json(story, viewed_by_me, views_count) do
    %{
      id: story.id,
      content: story.content,
      media_url: story.media_url,
      media_type: story.media_type,
      location: story.location,
      mentions: story.mentions,
      published_at: story.inserted_at,
      expires_at: story.expires_at,
      viewed_by_me: viewed_by_me,
      views_count: views_count
    }
  end

  defp user_json(user) do
    %{id: user.id, pin: user.pin, display_name: user.display_name, avatar_url: user.avatar_url}
  end

  defp count_views(moment_id) do
    from(v in View, where: v.moment_id == ^moment_id, select: count(v.id)) |> Repo.one() || 0
  end

  defp accepted_mentions(attrs, accepted_ids) do
    attrs
    |> get("mentions", [])
    |> case do
      ids when is_list(ids) ->
        Enum.filter(ids, &(is_binary(&1) and MapSet.member?(accepted_ids, &1))) |> Enum.uniq()

      _ ->
        []
    end
  end

  defp normalize_location(location) when is_map(location) do
    label = location |> get("label", "") |> to_string() |> String.trim() |> String.slice(0, 120)
    latitude = number_or_nil(get(location, "latitude"))
    longitude = number_or_nil(get(location, "longitude"))

    if label == "" and (is_nil(latitude) or is_nil(longitude)) do
      nil
    else
      %{label: label, latitude: latitude, longitude: longitude}
    end
  end

  defp normalize_location(_), do: nil

  defp normalize_text(value) when is_binary(value),
    do: value |> String.trim() |> String.slice(0, 250)

  defp normalize_text(_), do: ""

  defp number_or_nil(value) when is_number(value), do: value

  defp number_or_nil(value) when is_binary(value) do
    case Float.parse(value) do
      {number, ""} -> number
      _ -> nil
    end
  end

  defp number_or_nil(_), do: nil

  defp get(map, key, default \\ nil) when is_map(map) do
    case Map.fetch(map, key) do
      {:ok, value} ->
        value

      :error ->
        case Enum.find(map, fn {map_key, _value} ->
               is_atom(map_key) and Atom.to_string(map_key) == key
             end) do
          {_map_key, value} -> value
          nil -> default
        end
    end
  end
end
